package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.llm.ToolDefinition;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Plain unit test -- no Spring context. {@link AgentToolRepository} mocked; {@link ToolRegistry} real, seeded with fake tools of each {@link ToolRiskLevel}. */
class ToolPolicyEngineTest {

    private Tool fakeTool(String name, ToolRiskLevel riskLevel) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "test", Map.of("type", "object"));
            }

            @Override
            public ToolMetadata metadata() {
                return new ToolMetadata(name, ToolCategory.UTILITY, riskLevel, false, null);
            }

            @Override
            public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
                return ToolExecutionOutcome.success("{}");
            }
        };
    }

    @Test
    void readOnlyToolsDefaultToAutoExecute() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("search", ToolRiskLevel.READ_ONLY)));
        AgentToolRepository repository = mock(AgentToolRepository.class);
        ToolPolicyEngine engine = new ToolPolicyEngine(registry, repository);

        assertThat(engine.decide(UUID.randomUUID(), "search")).isEqualTo(ToolExecutionPolicy.AUTO_EXECUTE);
    }

    @Test
    void lowRiskToolsDefaultToAutoExecute() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("capture_lead", ToolRiskLevel.LOW_RISK)));
        AgentToolRepository repository = mock(AgentToolRepository.class);
        ToolPolicyEngine engine = new ToolPolicyEngine(registry, repository);

        assertThat(engine.decide(UUID.randomUUID(), "capture_lead")).isEqualTo(ToolExecutionPolicy.AUTO_EXECUTE);
    }

    @Test
    void highRiskToolsDefaultToRequireApproval() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("book_appointment", ToolRiskLevel.HIGH_RISK)));
        AgentToolRepository repository = mock(AgentToolRepository.class);
        ToolPolicyEngine engine = new ToolPolicyEngine(registry, repository);

        assertThat(engine.decide(UUID.randomUUID(), "book_appointment")).isEqualTo(ToolExecutionPolicy.REQUIRE_APPROVAL);
    }

    @Test
    void missingAgentToolConfigurationStillUsesTheSafeRiskBasedDefaultNeverAutoExecutingHighRisk() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("book_appointment", ToolRiskLevel.HIGH_RISK)));
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        when(repository.findByAgentIdAndToolName(agentId, "book_appointment")).thenReturn(Optional.empty());
        ToolPolicyEngine engine = new ToolPolicyEngine(registry, repository);

        assertThat(engine.decide(agentId, "book_appointment")).isEqualTo(ToolExecutionPolicy.REQUIRE_APPROVAL);
    }

    @Test
    void anExplicitAgentOverrideWinsOverTheRiskBasedDefault() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("book_appointment", ToolRiskLevel.HIGH_RISK)));
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        AgentTool agentTool = new AgentTool();
        agentTool.setPolicy(ToolExecutionPolicy.AUTO_EXECUTE);
        when(repository.findByAgentIdAndToolName(agentId, "book_appointment")).thenReturn(Optional.of(agentTool));
        ToolPolicyEngine engine = new ToolPolicyEngine(registry, repository);

        assertThat(engine.decide(agentId, "book_appointment")).isEqualTo(ToolExecutionPolicy.AUTO_EXECUTE);
    }

    @Test
    void anExplicitOverrideCanAlsoTightenALowRiskToolToRequireApproval() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("capture_lead", ToolRiskLevel.LOW_RISK)));
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        AgentTool agentTool = new AgentTool();
        agentTool.setPolicy(ToolExecutionPolicy.REQUIRE_APPROVAL);
        when(repository.findByAgentIdAndToolName(agentId, "capture_lead")).thenReturn(Optional.of(agentTool));
        ToolPolicyEngine engine = new ToolPolicyEngine(registry, repository);

        assertThat(engine.decide(agentId, "capture_lead")).isEqualTo(ToolExecutionPolicy.REQUIRE_APPROVAL);
    }

    @Test
    void anExplicitDenyOverrideIsHonoredRegardlessOfRiskLevel() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("search", ToolRiskLevel.READ_ONLY)));
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        AgentTool agentTool = new AgentTool();
        agentTool.setPolicy(ToolExecutionPolicy.DENY);
        when(repository.findByAgentIdAndToolName(agentId, "search")).thenReturn(Optional.of(agentTool));
        ToolPolicyEngine engine = new ToolPolicyEngine(registry, repository);

        assertThat(engine.decide(agentId, "search")).isEqualTo(ToolExecutionPolicy.DENY);
    }

    @Test
    void anUnregisteredToolDefensivelyDefaultsToTheStrictestPolicy() {
        ToolRegistry registry = new ToolRegistry(List.of());
        AgentToolRepository repository = mock(AgentToolRepository.class);
        UUID agentId = UUID.randomUUID();
        when(repository.findByAgentIdAndToolName(agentId, "ghost_tool")).thenReturn(Optional.empty());
        ToolPolicyEngine engine = new ToolPolicyEngine(registry, repository);

        assertThat(engine.decide(agentId, "ghost_tool")).isEqualTo(ToolExecutionPolicy.REQUIRE_APPROVAL);
    }
}
