package com.aiagent.platform.trace;

import com.aiagent.platform.conversation.ChatService;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

/**
 * Organization-scoped, permission-checked reads over {@link AgentTrace}/{@link AgentTraceStep},
 * plus a minimal replay entry point -- the only class a {@code TraceController} talks to. Every
 * method here resolves membership/permission FIRST, then always queries by {@code
 * (id, organizationId)} together -- see {@link AgentTrace}'s Javadoc's tenant-isolation rule; a
 * trace id alone is never sufficient.
 */
@Service
public class TraceService {

    private static final String PERMISSION_TRACE_VIEW = "TRACE_VIEW";

    private final AgentTraceRepository traceRepository;
    private final AgentTraceStepRepository stepRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final ChatService chatService;

    public TraceService(
            AgentTraceRepository traceRepository,
            AgentTraceStepRepository stepRepository,
            OrganizationMembershipService organizationMembershipService,
            ChatService chatService) {
        this.traceRepository = traceRepository;
        this.stepRepository = stepRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.chatService = chatService;
    }

    public List<AgentTrace> listTraces(UUID organizationId, Long userId, UUID agentId, int limit) {
        requireView(organizationId, userId);
        Pageable page = PageRequest.of(0, Math.max(1, Math.min(limit, 200)), Sort.by(Sort.Direction.DESC, "startedAt"));
        return agentId != null
                ? traceRepository.findByOrganizationIdAndAgentIdOrderByStartedAtDesc(organizationId, agentId, page)
                : traceRepository.findByOrganizationIdOrderByStartedAtDesc(organizationId, page);
    }

    public AgentTrace getTrace(UUID organizationId, UUID traceId, Long userId) {
        requireView(organizationId, userId);
        return traceRepository.findByIdAndOrganizationId(traceId, organizationId).orElseThrow(TraceNotFoundException::new);
    }

    public List<AgentTraceStep> getSteps(UUID organizationId, UUID traceId, Long userId) {
        AgentTrace trace = getTrace(organizationId, traceId, userId);
        return stepRepository.findByTraceIdOrderBySequenceNumberAsc(trace.getId());
    }

    /**
     * Replays a trace's original request through the REAL runtime in {@code dryRun=true} mode
     * (see {@code ChatService#sendMessage}'s 4-arg overload) -- never the trace's stored, possibly
     * stale steps. The replay always runs in a brand-new conversation and produces a brand-new
     * {@link AgentTrace} (tagged {@link AgentTraceExecutionType#REPLAY}); the original trace is
     * never mutated. Simulated tool execution only -- see {@code ToolExecutionContext}'s Javadoc
     * -- so replaying a case that originally booked/emailed/synced never repeats that side effect.
     */
    public UUID replay(UUID organizationId, UUID traceId, Long userId) {
        AgentTrace trace = getTrace(organizationId, traceId, userId);
        List<AgentTraceStep> steps = stepRepository.findByTraceIdOrderBySequenceNumberAsc(trace.getId());
        String originalInput = steps.stream()
                .filter(step -> step.getStepType() == TraceStepType.REQUEST)
                .findFirst()
                .map(AgentTraceStep::getInputSummary)
                .orElseThrow(TraceReplayNotAvailableException::new);

        ChatService.ChatResult result = chatService.sendMessage(trace.getAgentId(), null, originalInput, true);
        return result.traceId();
    }

    private void requireView(UUID organizationId, Long userId) {
        var membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_TRACE_VIEW);
    }
}
