package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.llm.ToolResult;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain unit test -- no Spring context, no real {@code KnowledgeSearchTool}. Uses small
 * hand-written {@link Tool} fakes so every failure mode {@link ToolExecutor} is responsible for
 * (unknown tool, invalid arguments, timeout, an unexpected exception, an oversized result) can be
 * exercised deterministically and without a real network/database dependency.
 */
class ToolExecutorTest {

    private static final Map<String, Object> QUERY_SCHEMA =
            Map.of("type", "object", "properties", Map.of("query", Map.of("type", "string")), "required", List.of("query"));

    private ToolExecutionContext context() {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "visitor-1", "req-1");
    }

    private ToolExecutor executor(Tool... tools) {
        return executor(10, 4096, 8192, tools);
    }

    private ToolExecutor executor(long timeoutSeconds, int maxArgumentSizeBytes, int maxResultSizeBytes, Tool... tools) {
        ToolRegistry registry = new ToolRegistry(List.of(tools));
        return new ToolExecutor(registry, new ToolArgumentValidator(JsonMapper.builder().build()), timeoutSeconds, maxArgumentSizeBytes, maxResultSizeBytes);
    }

    private Tool tool(String name, java.util.function.Function<JsonNode, ToolExecutionOutcome> behavior) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "test tool", QUERY_SCHEMA);
            }

            @Override
            public ToolMetadata metadata() {
                return new ToolMetadata(name, ToolCategory.UTILITY, ToolRiskLevel.LOW_RISK, false, null);
            }

            @Override
            public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext ctx) {
                return behavior.apply(arguments);
            }
        };
    }

    @Test
    void successfulExecutionReturnsTheToolsResultVerbatim() {
        Tool echo = tool("echo", args -> ToolExecutionOutcome.success("{\"answer\":\"" + args.get("query").asString() + "\"}"));
        ToolExecutor executor = executor(echo);

        ToolResult result = executor.execute(new ToolCall("call-1", "echo", "{\"query\":\"hello\"}"), context());

        assertThat(result.success()).isTrue();
        assertThat(result.toolCallId()).isEqualTo("call-1");
        assertThat(result.toolName()).isEqualTo("echo");
        assertThat(result.resultJson()).isEqualTo("{\"answer\":\"hello\"}");
    }

    @Test
    void unknownToolNameFailsSafelyWithoutExecutingAnything() {
        ToolExecutor executor = executor();

        ToolResult result = executor.execute(new ToolCall("call-1", "does_not_exist", "{}"), context());

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("Unknown tool");
    }

    @Test
    void malformedArgumentsFailSafelyWithoutInvokingTheTool() {
        Tool neverCalled = tool("strict", args -> {
            throw new AssertionError("must not be invoked when arguments are invalid");
        });
        ToolExecutor executor = executor(neverCalled);

        ToolResult result = executor.execute(new ToolCall("call-1", "strict", "{}"), context());

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("Invalid arguments");
    }

    @Test
    void oversizedArgumentsFailSafelyWithoutInvokingTheTool() {
        Tool neverCalled = tool("strict", args -> {
            throw new AssertionError("must not be invoked when arguments are oversized");
        });
        ToolExecutor executor = executor(10, 16, 8192, neverCalled);

        ToolResult result = executor.execute(new ToolCall("call-1", "strict", "{\"query\":\"this is way too long for the limit\"}"), context());

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("Invalid arguments");
    }

    @Test
    void aToolReportingItsOwnFailureIsRelayedAsASafeFailureResult() {
        Tool failing = tool("failing", args -> ToolExecutionOutcome.failure("nothing found"));
        ToolExecutor executor = executor(failing);

        ToolResult result = executor.execute(new ToolCall("call-1", "failing", "{\"query\":\"x\"}"), context());

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).isEqualTo("nothing found");
    }

    @Test
    void anUnexpectedExceptionFromTheToolNeverPropagatesAndBecomesASafeFailure() {
        Tool broken = tool("broken", args -> {
            throw new RuntimeException("boom -- some internal detail that must never leak");
        });
        ToolExecutor executor = executor(broken);

        ToolResult result = executor.execute(new ToolCall("call-1", "broken", "{\"query\":\"x\"}"), context());

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).doesNotContain("boom").doesNotContain("some internal detail");
    }

    @Test
    void aToolThatNeverReturnsIsCancelledAtTheConfiguredTimeout() {
        Tool hung = tool("hung", args -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ToolExecutionOutcome.success("{}");
        });
        ToolExecutor executor = executor(1, 4096, 8192, hung);

        long start = System.nanoTime();
        ToolResult result = executor.execute(new ToolCall("call-1", "hung", "{\"query\":\"x\"}"), context());
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("timed out");
        assertThat(elapsedMs).isLessThan(4000);
    }

    @Test
    void aResultExceedingTheMaxSizeIsRejectedRatherThanForwardedToTheModel() {
        Tool verbose = tool("verbose", args -> ToolExecutionOutcome.success("{\"data\":\"" + "x".repeat(100) + "\"}"));
        ToolExecutor executor = executor(10, 4096, 32, verbose);

        ToolResult result = executor.execute(new ToolCall("call-1", "verbose", "{\"query\":\"x\"}"), context());

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).contains("exceeded the maximum allowed size");
    }
}
