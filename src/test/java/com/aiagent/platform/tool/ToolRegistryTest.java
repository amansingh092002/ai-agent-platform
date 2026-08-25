package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.llm.ToolDefinition;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Plain unit test -- no Spring context. Proves {@link ToolRegistry} only ever exposes explicitly-registered (constructor-injected) tools, fails fast on a name collision, and reports an unknown name safely rather than throwing during lookup. */
class ToolRegistryTest {

    private Tool fakeTool(String name) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "a test tool", Map.of("type", "object"));
            }

            @Override
            public ToolMetadata metadata() {
                return new ToolMetadata(name, ToolCategory.UTILITY, ToolRiskLevel.LOW_RISK, false, null);
            }

            @Override
            public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
                return ToolExecutionOutcome.success("{}");
            }
        };
    }

    @Test
    void registersEveryDistinctlyNamedToolPassedToTheConstructor() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("tool_a"), fakeTool("tool_b")));

        assertThat(registry.list()).extracting(ToolDefinition::name).containsExactlyInAnyOrder("tool_a", "tool_b");
    }

    @Test
    void constructionFailsFastOnADuplicateToolName() {
        assertThatThrownBy(() -> new ToolRegistry(List.of(fakeTool("duplicate"), fakeTool("duplicate"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("duplicate");
    }

    @Test
    void getReturnsTheRegisteredToolByItsExactName() {
        Tool tool = fakeTool("search_knowledge_base");
        ToolRegistry registry = new ToolRegistry(List.of(tool));

        assertThat(registry.get("search_knowledge_base")).contains(tool);
    }

    @Test
    void getReturnsEmptyForAnUnknownToolNameRatherThanThrowing() {
        ToolRegistry registry = new ToolRegistry(List.of(fakeTool("known_tool")));

        assertThat(registry.get("does_not_exist")).isEmpty();
    }

    @Test
    void requireThrowsANamedNotFoundExceptionForAnUnknownTool() {
        ToolRegistry registry = new ToolRegistry(List.of());

        assertThatThrownBy(() -> registry.require("ghost_tool"))
                .isInstanceOf(ToolNotFoundException.class)
                .hasMessageContaining("ghost_tool");
    }

    @Test
    void anEmptyRegistryListsNoTools() {
        ToolRegistry registry = new ToolRegistry(List.of());

        assertThat(registry.list()).isEmpty();
    }
}
