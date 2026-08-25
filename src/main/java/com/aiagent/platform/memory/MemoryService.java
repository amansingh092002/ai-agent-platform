package com.aiagent.platform.memory;

import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns durable-memory validation, tenant/agent/subject scoping, and the write conflict strategy.
 * Two distinct call surfaces, exactly like {@code LeadService}: {@link #saveMemory}/{@link
 * #deleteMemory}/{@link #deleteAllMemory} are tool-facing (called only from {@code
 * SaveMemoryTool}/{@code ForgetMemoryTool} with an already-trusted {@code
 * ToolExecutionContext}-derived organization/agent/subject -- no RBAC check here, matching {@code
 * LeadService#captureLead}); {@link #listForAgent}/{@link #deleteById} are dashboard-facing and
 * require an authenticated caller's organization membership, matching {@code
 * LeadService#listLeads}/{@code AgentToolService}'s read/write permission split.
 *
 * <p><strong>Update (conflict) strategy -- last-explicit-statement-wins, never silently:</strong>
 * every memory in this phase is created from the model directly relaying something the customer
 * just said (see {@code MemoryType}/{@code MemorySource}'s Javadoc) -- there is no separate
 * "automatic inference" path that could disagree with an explicit statement, so the only
 * conflict that can occur is the SAME customer restating a fact under the same {@code
 * (memoryType, key)} (e.g. "actually my budget is now 1 Cr" after previously saying 80L). For a
 * self-reported preference, the customer is the sole source of truth and is entitled to change
 * their mind, so the newest explicit statement replaces the stored value -- {@link #saveMemory}
 * always upserts in place (never creates a second row for the same key, see the migration's
 * unique constraint) and returns the previous value in {@link MemoryUpsertResult} specifically so
 * the caller can have the model acknowledge the change ("updated your budget to 1 Cr, previously
 * 80L") rather than silently swapping it with no trace -- {@code @Version} optimistic locking
 * additionally means a genuinely concurrent double-update (two tool calls racing on the exact
 * same key) still resolves to one deterministic final value, never a lost/corrupted write.
 */
@Service
public class MemoryService {

    private static final Logger log = LoggerFactory.getLogger(MemoryService.class);

    private static final String PERMISSION_AGENT_MANAGE = "AGENT_MANAGE";
    private static final int MAX_VALUE_LENGTH = 1000;
    private static final int MAX_KEY_LENGTH = 100;

    private final AgentMemoryRepository agentMemoryRepository;
    private final OrganizationMembershipService organizationMembershipService;

    public MemoryService(AgentMemoryRepository agentMemoryRepository, OrganizationMembershipService organizationMembershipService) {
        this.agentMemoryRepository = agentMemoryRepository;
        this.organizationMembershipService = organizationMembershipService;
    }

    @Transactional
    public MemoryUpsertResult saveMemory(
            UUID organizationId, UUID agentId, MemorySubjectRef subject, MemoryType memoryType, String key, String value) {
        String normalizedKey = normalize(key, "key");
        String normalizedValue = normalize(value, "value");
        if (normalizedKey.length() > MAX_KEY_LENGTH) {
            throw new MemoryValidationException("Memory key must be at most " + MAX_KEY_LENGTH + " characters");
        }
        if (normalizedValue.length() > MAX_VALUE_LENGTH) {
            throw new MemoryValidationException("Memory value must be at most " + MAX_VALUE_LENGTH + " characters");
        }

        Optional<AgentMemory> existing = agentMemoryRepository.findByAgentIdAndSubjectTypeAndSubjectIdAndMemoryTypeAndKey(
                agentId, subject.subjectType(), subject.subjectId(), memoryType, normalizedKey);

        boolean created = existing.isEmpty();
        AgentMemory memory = existing.orElseGet(AgentMemory::new);
        String previousValue = existing.map(AgentMemory::getValue).orElse(null);
        if (created) {
            memory.setOrganizationId(organizationId);
            memory.setAgentId(agentId);
            memory.setSubjectType(subject.subjectType());
            memory.setSubjectId(subject.subjectId());
            memory.setMemoryType(memoryType);
            memory.setKey(normalizedKey);
        }
        memory.setValue(normalizedValue);
        memory.setSource(MemorySource.CONVERSATION);
        memory.setConfidence(MemoryConfidence.HIGH);

        try {
            AgentMemory saved = agentMemoryRepository.save(memory);
            return new MemoryUpsertResult(saved, created, previousValue);
        } catch (DataIntegrityViolationException ex) {
            // A concurrent save_memory call for the exact same (agent, subject, type, key) won
            // the race between our lookup above and this insert -- retry as an update against
            // whatever it created, same pattern as LeadService's concurrent-insert handling.
            log.info("Memory save raced a concurrent insert for the same key; retrying as an update agentId={}", agentId);
            AgentMemory winner = agentMemoryRepository
                    .findByAgentIdAndSubjectTypeAndSubjectIdAndMemoryTypeAndKey(
                            agentId, subject.subjectType(), subject.subjectId(), memoryType, normalizedKey)
                    .orElseThrow(() -> new IllegalStateException("Memory insert conflicted but no row could be found"));
            String racedPreviousValue = winner.getValue();
            winner.setValue(normalizedValue);
            winner.setSource(MemorySource.CONVERSATION);
            winner.setConfidence(MemoryConfidence.HIGH);
            return new MemoryUpsertResult(agentMemoryRepository.save(winner), false, racedPreviousValue);
        }
    }

    /** Returns how many rows were actually deleted (0 or 1) -- {@code ForgetMemoryTool} uses this to tell the model/customer whether there was anything to forget. */
    @Transactional
    public int deleteMemory(UUID agentId, MemorySubjectRef subject, MemoryType memoryType, String key) {
        String normalizedKey = normalize(key, "key");
        Optional<AgentMemory> existing = agentMemoryRepository.findByAgentIdAndSubjectTypeAndSubjectIdAndMemoryTypeAndKey(
                agentId, subject.subjectType(), subject.subjectId(), memoryType, normalizedKey);
        existing.ifPresent(agentMemoryRepository::delete);
        return existing.isPresent() ? 1 : 0;
    }

    @Transactional
    public int deleteAllMemory(UUID agentId, MemorySubjectRef subject) {
        List<AgentMemory> existing = agentMemoryRepository
                .findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(agentId, subject.subjectType(), subject.subjectId());
        agentMemoryRepository.deleteAll(existing);
        return existing.size();
    }

    @Transactional(readOnly = true)
    public List<AgentMemory> retrieveForSubject(UUID agentId, MemorySubjectRef subject) {
        return agentMemoryRepository.findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(
                agentId, subject.subjectType(), subject.subjectId());
    }

    /** Dashboard-facing: any active organization member may view stored memory -- matches {@code LeadService#listLeads}'s read/write split. */
    @Transactional(readOnly = true)
    public List<AgentMemory> listForAgent(UUID organizationId, UUID agentId, Long callerId) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        return agentMemoryRepository.findByOrganizationIdAndAgentIdOrderByUpdatedAtDesc(organizationId, agentId);
    }

    /** Dashboard-facing deletion requires {@code AGENT_MANAGE} -- matches every other agent-configuration write in this codebase. */
    @Transactional
    public void deleteById(UUID organizationId, UUID agentId, UUID memoryId, Long callerId) {
        var membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);

        AgentMemory memory = agentMemoryRepository.findById(memoryId).orElseThrow(MemoryNotFoundException::new);
        if (!memory.getOrganizationId().equals(organizationId) || !memory.getAgentId().equals(agentId)) {
            throw new MemoryNotFoundException();
        }
        agentMemoryRepository.delete(memory);
    }

    private String normalize(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new MemoryValidationException("Memory " + fieldName + " must not be blank");
        }
        return value.trim();
    }
}
