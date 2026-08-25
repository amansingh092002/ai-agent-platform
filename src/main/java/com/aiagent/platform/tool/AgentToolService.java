package com.aiagent.platform.tool;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.tool.dto.AgentToolRequest;
import com.aiagent.platform.tool.dto.AgentToolResponse;
import com.aiagent.platform.tool.dto.AvailableToolResponse;
import com.aiagent.platform.tool.dto.PatchAgentToolRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns per-agent tool enablement/configuration -- the "Organization -&gt; Agent -&gt; Enabled
 * Tools" side of Phase D. {@code toolName} is always validated against the live {@link
 * ToolRegistry} before any write: a name that isn't a real registered tool (e.g. a frontend
 * request for {@code "delete_database"}) is rejected with {@link ToolNotFoundException} --
 * exactly the same "no arbitrary name can cause anything to happen" guarantee {@link
 * ToolRegistry} already provides at execution time, applied here at configuration time too.
 *
 * <p>Follows {@code AgentService}'s exact authorization sequence: resolve active membership,
 * require {@code AGENT_MANAGE} for any write (reads only require active membership -- matching
 * {@code AgentService}'s own read/write split), verify the organization isn't archived for
 * writes, then resolve the agent scoped to that organization. No new permission code is
 * introduced -- tool enablement is agent configuration, the same class of operation
 * {@code AGENT_MANAGE}/{@code AGENT_VIEW} already cover.
 */
@Service
public class AgentToolService {

    private static final String PERMISSION_AGENT_MANAGE = "AGENT_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final AgentToolRepository agentToolRepository;
    private final ToolRegistry toolRegistry;
    private final ToolPolicyEngine toolPolicyEngine;
    private final ToolArgumentValidator argumentValidator;
    private final int maxConfigurationSizeBytes;
    private final PlanLimitService planLimitService;

    public AgentToolService(
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            AgentToolRepository agentToolRepository,
            ToolRegistry toolRegistry,
            ToolPolicyEngine toolPolicyEngine,
            ToolArgumentValidator argumentValidator,
            @Value("${app.tools.max-argument-size-bytes:4096}") int maxConfigurationSizeBytes,
            PlanLimitService planLimitService) {
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.agentToolRepository = agentToolRepository;
        this.toolRegistry = toolRegistry;
        this.toolPolicyEngine = toolPolicyEngine;
        this.argumentValidator = argumentValidator;
        this.maxConfigurationSizeBytes = maxConfigurationSizeBytes;
        this.planLimitService = planLimitService;
    }

    @Transactional(readOnly = true)
    public List<AgentToolResponse> listConfigured(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        requireAgent(organizationId, agentId);
        return agentToolRepository.findByAgentId(agentId).stream().map(this::toResponse).toList();
    }

    /** The full registered-tool catalog, each entry merged with this agent's current enablement/configuration (or disabled defaults if never configured). */
    @Transactional(readOnly = true)
    public List<AvailableToolResponse> listAvailable(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        requireAgent(organizationId, agentId);

        Map<String, AgentTool> configuredByName = new LinkedHashMap<>();
        for (AgentTool agentTool : agentToolRepository.findByAgentId(agentId)) {
            configuredByName.put(agentTool.getToolName(), agentTool);
        }

        return toolRegistry.listAll().stream()
                .map(tool -> toAvailableResponse(agentId, tool, configuredByName.get(tool.definition().name())))
                .toList();
    }

    /** Full-replacement: after this call, the agent's enabled/configured tool set is exactly {@code requests} -- any registered tool not mentioned ends up with no row (disabled). */
    @Transactional
    public List<AgentToolResponse> replace(UUID organizationId, UUID agentId, Long userId, List<AgentToolRequest> requests) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());
        requireAgent(organizationId, agentId);

        for (AgentToolRequest request : requests) {
            requireRegisteredTool(request.toolName());
            validateConfiguration(request.toolName(), request.configurationJson());
            if (request.enabled()) {
                requireCapabilityForTool(organizationId, request.toolName());
            }
        }

        // flush() is required here, not optional: without it, Hibernate's default flush ordering
        // can emit the INSERTs below before these DELETEs reach the database, which would violate
        // uq_agent_tools_agent_tool_name whenever a request re-enables a tool that was already
        // enabled (the exact same (agent_id, tool_name) pair briefly "exists twice" otherwise).
        agentToolRepository.deleteByAgentId(agentId);
        agentToolRepository.flush();
        List<AgentTool> saved = requests.stream()
                .map(request -> {
                    AgentTool agentTool = new AgentTool();
                    agentTool.setAgentId(agentId);
                    agentTool.setToolName(request.toolName());
                    agentTool.setEnabled(request.enabled());
                    agentTool.setConfigurationJson(request.configurationJson());
                    agentTool.setPolicy(request.policy());
                    return agentToolRepository.save(agentTool);
                })
                .toList();

        return saved.stream().map(this::toResponse).toList();
    }

    /** Partial update for a single tool; creates the row if this is the agent's first change to it. */
    @Transactional
    public AgentToolResponse patch(UUID organizationId, UUID agentId, Long userId, String toolName, PatchAgentToolRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());
        requireAgent(organizationId, agentId);
        requireRegisteredTool(toolName);

        if (request.configurationJson() != null) {
            validateConfiguration(toolName, request.configurationJson());
        }
        if (Boolean.TRUE.equals(request.enabled())) {
            requireCapabilityForTool(organizationId, toolName);
        }

        AgentTool agentTool = agentToolRepository.findByAgentIdAndToolName(agentId, toolName).orElseGet(() -> {
            AgentTool created = new AgentTool();
            created.setAgentId(agentId);
            created.setToolName(toolName);
            created.setEnabled(false);
            return created;
        });

        if (request.enabled() != null) {
            agentTool.setEnabled(request.enabled());
        }
        if (request.configurationJson() != null) {
            agentTool.setConfigurationJson(request.configurationJson());
        }
        if (request.policy() != null) {
            agentTool.setPolicy(request.policy());
        }

        return toResponse(agentToolRepository.save(agentTool));
    }

    private void requireRegisteredTool(String toolName) {
        toolRegistry.get(toolName).orElseThrow(() -> new ToolNotFoundException(toolName));
    }

    /** Only ENABLING a tool is plan-gated -- disabling one (or leaving it as-is) never is, so a downgrade never blocks turning something off. Only {@code COMMUNICATION} ({@code send_email}) and {@code MEMORY} tools currently have a capability -- every other category has no gate here (see {@code PlanLimitService}'s Javadoc for the full, deliberately narrow list). */
    private void requireCapabilityForTool(UUID organizationId, String toolName) {
        ToolCategory category = toolRegistry.require(toolName).metadata().category();
        if (category == ToolCategory.COMMUNICATION) {
            planLimitService.requireCapability(organizationId, BillingCapability.EMAIL);
        } else if (category == ToolCategory.MEMORY) {
            planLimitService.requireCapability(organizationId, BillingCapability.MEMORY);
        }
    }

    /** {@code null}/blank configuration is always allowed (a tool with no configuration set simply uses its own defaults); non-blank configuration is validated against the tool's declared schema exactly like tool-call arguments are. */
    private void validateConfiguration(String toolName, String configurationJson) {
        if (configurationJson == null || configurationJson.isBlank()) {
            return;
        }
        Tool tool = toolRegistry.require(toolName);
        Map<String, Object> schema = tool.metadata().configurationSchema();
        if (schema == null) {
            throw new ToolArgumentValidationException("This tool does not accept configuration");
        }
        argumentValidator.validate(schema, configurationJson, maxConfigurationSizeBytes);
    }

    private Agent requireAgent(UUID organizationId, UUID agentId) {
        return agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(AgentNotFoundException::new);
    }

    private AvailableToolResponse toAvailableResponse(UUID agentId, Tool tool, AgentTool configured) {
        ToolDefinition definition = tool.definition();
        ToolMetadata metadata = tool.metadata();
        return new AvailableToolResponse(
                definition.name(),
                metadata.displayName(),
                definition.description(),
                metadata.category(),
                metadata.riskLevel(),
                metadata.requiresConfiguration(),
                metadata.configurationSchema(),
                configured != null && Boolean.TRUE.equals(configured.getEnabled()),
                configured == null ? null : configured.getConfigurationJson(),
                configured == null ? null : configured.getPolicy(),
                toolPolicyEngine.decide(agentId, definition.name()));
    }

    private AgentToolResponse toResponse(AgentTool agentTool) {
        return new AgentToolResponse(
                agentTool.getId(),
                agentTool.getAgentId(),
                agentTool.getToolName(),
                Boolean.TRUE.equals(agentTool.getEnabled()),
                agentTool.getConfigurationJson(),
                agentTool.getPolicy(),
                agentTool.getCreatedAt(),
                agentTool.getUpdatedAt());
    }
}
