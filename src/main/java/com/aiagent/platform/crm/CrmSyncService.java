package com.aiagent.platform.crm;

import com.aiagent.platform.analytics.OutcomeEventService;
import com.aiagent.platform.analytics.OutcomeSourceType;
import com.aiagent.platform.analytics.OutcomeStatus;
import com.aiagent.platform.analytics.OutcomeType;
import com.aiagent.platform.lead.Lead;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Synchronizes a local {@link Lead} to whichever external CRM is connected, if any. This class
 * NEVER throws -- a CRM sync problem must never fail the tool call (usually {@code
 * LeadCaptureTool}) that triggered it, matching the phase's own explicit "never lose the local
 * lead because CRM is unavailable" requirement. The local {@link Lead} row remains this
 * platform's sole source of truth regardless of sync outcome; {@link LeadExternalMapping} records
 * only where (if anywhere) it is also mirrored.
 *
 * <p>There is deliberately no {@code InternalCrmProvider} NullObject the way {@code
 * BookingProviderResolver} has {@code InternalBookingProvider} -- unlike appointment booking,
 * there is no meaningful "internal CRM" to fall back to (the {@code Lead} row itself already IS
 * the internal system of record being synchronized FROM, not an alternate fulfillment path), so
 * "not connected" is modeled here as "skip synchronization entirely," not as a second provider
 * implementation.
 *
 * <p><strong>Duplicate handling:</strong> a real Postgres unique constraint ({@code
 * uq_lead_external_mappings_lead_provider}, see V20) backs the check-then-upsert below -- a
 * concurrent sync attempt for the same lead racing to CREATE the first mapping row is retried as
 * an update, same pattern as {@code LeadService}/{@code MemoryService}'s own duplicate handling.
 */
@Service
public class CrmSyncService {

    private static final Logger log = LoggerFactory.getLogger(CrmSyncService.class);

    private final OrganizationCrmConnectionRepository connectionRepository;
    private final LeadExternalMappingRepository mappingRepository;
    private final List<CrmProvider> providers;
    private final OutcomeEventService outcomeEventService;

    public CrmSyncService(
            OrganizationCrmConnectionRepository connectionRepository,
            LeadExternalMappingRepository mappingRepository,
            List<CrmProvider> providers,
            OutcomeEventService outcomeEventService) {
        this.outcomeEventService = outcomeEventService;
        this.connectionRepository = connectionRepository;
        this.mappingRepository = mappingRepository;
        this.providers = providers;
    }

    /** Called by {@code LeadService} immediately after a local lead is durably persisted -- see the class Javadoc for why this never throws. */
    public void syncLeadIfConnected(Lead lead) {
        Optional<OrganizationCrmConnection> connection =
                connectionRepository.findByOrganizationIdAndProvider(lead.getOrganizationId(), CrmProviderType.HUBSPOT);
        if (connection.isEmpty() || connection.get().getStatus() != CrmConnectionStatus.CONNECTED) {
            // NOT_CONNECTED/DISCONNECTED/ERROR all skip silently here -- ERROR is still surfaced
            // honestly (never falsely reported as SYNCED) via whatever LeadExternalMapping row
            // already exists from a prior successful sync; there is nothing new to attempt until
            // the organization reconnects.
            return;
        }

        try {
            CrmProvider provider = resolveProvider(CrmProviderType.HUBSPOT);
            CrmLeadData data = new CrmLeadData(lead.getName(), lead.getEmail(), lead.getPhone(), lead.getCompany(), lead.getRequirement());
            upsertMapping(lead, provider, data);
        } catch (RuntimeException ex) {
            // Defense in depth: HubSpotCrmProvider itself already catches every provider failure
            // and returns a safe CrmSyncResult.failure -- this catch exists only so a genuinely
            // unexpected exception (e.g. a database error persisting the mapping) still can never
            // propagate out of this method and fail the lead capture that triggered it.
            log.error("CRM sync failed unexpectedly for leadId={} organizationId={}", lead.getId(), lead.getOrganizationId(), ex);
        }
    }

    /**
     * Tool-facing: lets the model add a note to an already-synchronized lead's CRM record.
     * Returns a real result (unlike {@link #syncLeadIfConnected}) since the caller needs to tell
     * the model/customer whether this succeeded.
     *
     * <p><strong>Tenant isolation:</strong> the mapping lookup is scoped by {@code
     * organizationId} as well as {@code leadId} -- {@code leadId} alone is not trusted to already
     * belong to the caller's organization, even though {@code AddCrmNoteTool}'s current lookup
     * happens to guarantee that; this method is public and must not silently rely on every future
     * caller reproducing that guarantee (see the phase's own "never trust... external object ID"
     * requirement).
     */
    public CrmSyncResult addNote(UUID organizationId, UUID leadId, String note) {
        Optional<OrganizationCrmConnection> connection = connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT);
        if (connection.isEmpty() || connection.get().getStatus() != CrmConnectionStatus.CONNECTED) {
            return CrmSyncResult.failure("No CRM is currently connected for this organization.");
        }
        Optional<LeadExternalMapping> mapping = mappingRepository.findByLeadIdAndOrganizationIdAndProvider(leadId, organizationId, CrmProviderType.HUBSPOT);
        if (mapping.isEmpty() || mapping.get().getStatus() != CrmSyncStatus.SYNCED || mapping.get().getExternalId() == null) {
            return CrmSyncResult.failure("This lead has not been synchronized to the CRM yet.");
        }
        CrmProvider provider = resolveProvider(CrmProviderType.HUBSPOT);
        return provider.addNote(organizationId, mapping.get().getExternalId(), note);
    }

    private void upsertMapping(Lead lead, CrmProvider provider, CrmLeadData data) {
        Optional<LeadExternalMapping> existing = mappingRepository.findByLeadIdAndProvider(lead.getId(), CrmProviderType.HUBSPOT);
        boolean isNew = existing.isEmpty();
        LeadExternalMapping mapping = existing.orElseGet(() -> {
            LeadExternalMapping created = new LeadExternalMapping();
            created.setLeadId(lead.getId());
            created.setOrganizationId(lead.getOrganizationId());
            created.setProvider(CrmProviderType.HUBSPOT);
            return created;
        });

        CrmSyncResult result = mapping.getExternalId() != null
                ? provider.updateLead(lead.getOrganizationId(), mapping.getExternalId(), data)
                : provider.findOrCreateLead(lead.getOrganizationId(), data);
        applyResult(mapping, result);

        try {
            mappingRepository.save(mapping);
        } catch (DataIntegrityViolationException ex) {
            if (!isNew) {
                throw ex;
            }
            log.info("CRM mapping save raced a concurrent insert for the same lead; retrying as an update leadId={}", lead.getId());
            LeadExternalMapping winner = mappingRepository.findByLeadIdAndProvider(lead.getId(), CrmProviderType.HUBSPOT)
                    .orElseThrow(() -> new IllegalStateException("CRM mapping insert conflicted but no row could be found"));
            applyResult(winner, result);
            mappingRepository.save(winner);
        }

        // Idempotent per lead (see outcome_events' uniqueness constraint) -- tracks "was this lead
        // EVER successfully synced," not one row per sync attempt; a later re-sync of an
        // already-synced lead is a no-op here, which is the correct business meaning.
        if (result.success()) {
            outcomeEventService.record(
                    lead.getOrganizationId(), lead.getAgentId(), lead.getConversationId(), OutcomeType.CRM_SYNCED, OutcomeStatus.SUCCESS,
                    OutcomeSourceType.LEAD, lead.getId(), null);
        }
    }

    private void applyResult(LeadExternalMapping mapping, CrmSyncResult result) {
        if (result.success()) {
            mapping.setExternalId(result.externalId());
            mapping.setStatus(CrmSyncStatus.SYNCED);
            mapping.setLastError(null);
        } else {
            mapping.setStatus(CrmSyncStatus.FAILED);
            mapping.setLastError(result.errorMessage());
        }
        mapping.setLastSyncedAt(LocalDateTime.now());
    }

    private CrmProvider resolveProvider(CrmProviderType type) {
        return providers.stream()
                .filter(p -> p.getProviderType() == type)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No CrmProvider registered for " + type));
    }
}
