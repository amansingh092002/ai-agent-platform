package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.guardrail.AgentGuardrailPolicyRepository;
import com.aiagent.platform.guardrail.GuardrailEngine;
import com.aiagent.platform.guardrail.GuardrailPolicyResolver;
import com.aiagent.platform.guardrail.OrganizationGuardrailPolicy;
import com.aiagent.platform.guardrail.OrganizationGuardrailPolicyRepository;
import com.aiagent.platform.guardrail.PiiRedactor;
import com.aiagent.platform.guardrail.PolicyDecisionAction;
import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolResult;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain unit test -- no Spring context. Proves {@link ToolCallResolver#resolve}'s precedence
 * rule (see the phase's own example): a tool-level {@code AUTO_EXECUTE} is overridden to {@code
 * DENY}/{@code REQUIRE_APPROVAL} by a stricter organization guardrail decision, and the guardrail
 * can never loosen a tool-level {@code DENY} back to something more permissive.
 */
class ToolCallResolverGuardrailTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private GuardrailEngine engineDenyingSendEmail() {
        OrganizationGuardrailPolicy policy = new OrganizationGuardrailPolicy();
        policy.setBlockedEmailDomainsJson(objectMapper.writeValueAsString(List.of("blocked.example")));
        OrganizationGuardrailPolicyRepository orgRepo = mock(OrganizationGuardrailPolicyRepository.class);
        when(orgRepo.findByOrganizationId(any())).thenReturn(Optional.of(policy));
        AgentGuardrailPolicyRepository agentRepo = mock(AgentGuardrailPolicyRepository.class);
        when(agentRepo.findByAgentId(any())).thenReturn(Optional.empty());
        GuardrailPolicyResolver resolver = new GuardrailPolicyResolver(
                orgRepo, agentRepo, objectMapper, 4000, 1, PolicyDecisionAction.REDACT, PolicyDecisionAction.ALLOW, List.of(), List.of());
        return new GuardrailEngine(resolver, new PiiRedactor(), objectMapper);
    }

    private GuardrailEngine engineRequiringApprovalForAllTools() {
        OrganizationGuardrailPolicy policy = new OrganizationGuardrailPolicy();
        policy.setRequireApprovalForAllTools(true);
        OrganizationGuardrailPolicyRepository orgRepo = mock(OrganizationGuardrailPolicyRepository.class);
        when(orgRepo.findByOrganizationId(any())).thenReturn(Optional.of(policy));
        AgentGuardrailPolicyRepository agentRepo = mock(AgentGuardrailPolicyRepository.class);
        when(agentRepo.findByAgentId(any())).thenReturn(Optional.empty());
        GuardrailPolicyResolver resolver = new GuardrailPolicyResolver(
                orgRepo, agentRepo, objectMapper, 4000, 1, PolicyDecisionAction.REDACT, PolicyDecisionAction.ALLOW, List.of(), List.of());
        return new GuardrailEngine(resolver, new PiiRedactor(), objectMapper);
    }

    private Tool fakeAutoExecuteTool(String name) {
        return new Tool() {
            @Override
            public com.aiagent.platform.llm.ToolDefinition definition() {
                return new com.aiagent.platform.llm.ToolDefinition(name, "test", Map.of("type", "object"));
            }

            @Override
            public ToolMetadata metadata() {
                return new ToolMetadata(name, ToolCategory.UTILITY, ToolRiskLevel.LOW_RISK, false, null);
            }

            @Override
            public ToolExecutionOutcome execute(tools.jackson.databind.JsonNode arguments, ToolExecutionContext context) {
                return ToolExecutionOutcome.success("{\"sent\":true}");
            }
        };
    }

    @Test
    void aToolLevelAutoExecuteIsOverriddenToDenyByAnOrganizationGuardrail() {
        ToolRegistry toolRegistry = new ToolRegistry(List.of(fakeAutoExecuteTool("send_email")));
        ToolExecutor toolExecutor = mock(ToolExecutor.class);
        AgentToolRepository agentToolRepository = mock(AgentToolRepository.class);
        ToolPolicyEngine toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);
        ToolCallResolver resolver = new ToolCallResolver(toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository, engineDenyingSendEmail(), 5, 5);

        UUID agentId = UUID.randomUUID();
        ToolExecutionContext context = new ToolExecutionContext(UUID.randomUUID(), agentId, UUID.randomUUID(), "visitor-1", "req-1");
        ToolCall call = new ToolCall("call-1", "send_email", "{\"recipient\":\"x@blocked.example\",\"subject\":\"s\",\"body\":\"b\"}");

        Optional<ToolCallResolver.Resolution> resolution = resolver.resolve(call, context, Set.of("send_email"), 0);

        assertThat(resolution).isPresent();
        assertThat(resolution.get().result().success()).isFalse();
        assertThat(resolution.get().guardrailReasonCode()).isEqualTo("blocked_email_domain");
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void anOrganizationRequireApprovalForAllToolsOverridesToolLevelAutoExecute() {
        ToolRegistry toolRegistry = new ToolRegistry(List.of(fakeAutoExecuteTool("capture_lead")));
        ToolExecutor toolExecutor = mock(ToolExecutor.class);
        AgentToolRepository agentToolRepository = mock(AgentToolRepository.class);
        ToolPolicyEngine toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);
        ToolCallResolver resolver =
                new ToolCallResolver(toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository, engineRequiringApprovalForAllTools(), 5, 5);

        UUID agentId = UUID.randomUUID();
        ToolExecutionContext context = new ToolExecutionContext(UUID.randomUUID(), agentId, UUID.randomUUID(), "visitor-1", "req-1");
        ToolCall call = new ToolCall("call-1", "capture_lead", "{}");

        Optional<ToolCallResolver.Resolution> resolution = resolver.resolve(call, context, Set.of("capture_lead"), 0);

        assertThat(resolution).isEmpty();
        verify(toolExecutor, never()).execute(any(), any());
    }

    @Test
    void aToolLevelDenyIsNeverLoosenedByAnAllowingGuardrail() {
        ToolRegistry toolRegistry = new ToolRegistry(List.of(fakeAutoExecuteTool("book_appointment")));
        ToolExecutor toolExecutor = mock(ToolExecutor.class);
        AgentToolRepository agentToolRepository = mock(AgentToolRepository.class);
        when(agentToolRepository.findByAgentIdAndToolName(any(), any())).thenReturn(Optional.of(deniedAgentTool()));
        ToolPolicyEngine toolPolicyEngine = new ToolPolicyEngine(toolRegistry, agentToolRepository);
        ToolCallResolver resolver = new ToolCallResolver(
                toolRegistry, toolExecutor, toolPolicyEngine, agentToolRepository, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), 5, 5);

        UUID agentId = UUID.randomUUID();
        ToolExecutionContext context = new ToolExecutionContext(UUID.randomUUID(), agentId, UUID.randomUUID(), "visitor-1", "req-1");
        ToolCall call = new ToolCall("call-1", "book_appointment", "{}");

        Optional<ToolCallResolver.Resolution> resolution = resolver.resolve(call, context, Set.of("book_appointment"), 0);

        assertThat(resolution).isPresent();
        assertThat(resolution.get().result().success()).isFalse();
        verify(toolExecutor, never()).execute(any(), any());
    }

    private AgentTool deniedAgentTool() {
        AgentTool agentTool = new AgentTool();
        agentTool.setPolicy(ToolExecutionPolicy.DENY);
        return agentTool;
    }
}
