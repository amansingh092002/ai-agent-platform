package com.aiagent.platform.tool;

import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolResult;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The single place a {@link Tool} is ever actually invoked. Owns everything Phase 6/7 require so
 * no individual {@link Tool} implementation has to: unknown-tool handling, argument-schema
 * validation, an execution timeout, and a result-size cap -- every one of these turns into a
 * safe {@code ToolResult} failure, never an exception that could crash the surrounding chat
 * request. Nothing here ever holds a database transaction open (it doesn't start one at all;
 * whatever transaction boundaries a {@link Tool} itself needs are its own concern, same as an
 * {@code LlmProvider} call already works).
 *
 * <p>Runs each {@link Tool#execute} call on a virtual thread (Java 21+, already this project's
 * baseline) so a real per-call timeout can be enforced with {@link Future#get(long, TimeUnit)}
 * without needing to size or tune a fixed thread pool -- tool calls are short-lived, mostly
 * I/O-bound work, exactly what virtual threads are for.
 */
@Component
public class ToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);

    private final ToolRegistry toolRegistry;
    private final ToolArgumentValidator argumentValidator;
    private final ExecutorService executorService;
    private final long timeoutSeconds;
    private final int maxArgumentSizeBytes;
    private final int maxResultSizeBytes;

    public ToolExecutor(
            ToolRegistry toolRegistry,
            ToolArgumentValidator argumentValidator,
            @Value("${app.tools.execution-timeout-seconds:10}") long timeoutSeconds,
            @Value("${app.tools.max-argument-size-bytes:4096}") int maxArgumentSizeBytes,
            @Value("${app.tools.max-result-size-bytes:8192}") int maxResultSizeBytes) {
        this.toolRegistry = toolRegistry;
        this.argumentValidator = argumentValidator;
        this.executorService = Executors.newVirtualThreadPerTaskExecutor();
        this.timeoutSeconds = timeoutSeconds;
        this.maxArgumentSizeBytes = maxArgumentSizeBytes;
        this.maxResultSizeBytes = maxResultSizeBytes;
    }

    @PreDestroy
    void shutdown() {
        executorService.shutdownNow();
    }

    /** Never throws -- every failure mode (unknown tool, invalid arguments, timeout, an unexpected exception, an oversized result) becomes a {@link ToolResult} with {@code success=false}, which the caller sends back to the LLM as this call's result, exactly like a genuinely successful one. */
    public ToolResult execute(ToolCall call, ToolExecutionContext context) {
        long startNanos = System.nanoTime();
        Optional<Tool> maybeTool = toolRegistry.get(call.toolName());
        if (maybeTool.isEmpty()) {
            log.warn(
                    "Unknown tool requested toolName={} agentId={} requestId={}",
                    call.toolName(),
                    context.agentId(),
                    context.requestId());
            return ToolResult.failure(call.id(), call.toolName(), "Unknown tool: " + call.toolName());
        }
        Tool tool = maybeTool.get();

        JsonNode arguments;
        try {
            arguments = argumentValidator.validate(tool.definition().inputSchema(), call.argumentsJson(), maxArgumentSizeBytes);
        } catch (ToolArgumentValidationException ex) {
            log.warn(
                    "Tool argument validation failed toolName={} reason={} agentId={} requestId={}",
                    call.toolName(),
                    ex.getMessage(),
                    context.agentId(),
                    context.requestId());
            return ToolResult.failure(call.id(), call.toolName(), "Invalid arguments: " + ex.getMessage());
        }

        Future<ToolExecutionOutcome> future = executorService.submit(() -> tool.execute(arguments, context));
        ToolExecutionOutcome outcome;
        try {
            outcome = future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            log.warn(
                    "Tool execution timed out toolName={} agentId={} requestId={}",
                    call.toolName(),
                    context.agentId(),
                    context.requestId());
            return ToolResult.failure(call.id(), call.toolName(), "Tool execution timed out");
        } catch (Exception ex) {
            log.warn(
                    "Tool execution failed unexpectedly toolName={} agentId={} requestId={}",
                    call.toolName(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolResult.failure(call.id(), call.toolName(), "Tool execution failed");
        }

        long durationMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
        if (!outcome.success()) {
            log.info(
                    "Tool execution completed toolName={} success=false durationMs={} agentId={} requestId={}",
                    call.toolName(),
                    durationMs,
                    context.agentId(),
                    context.requestId());
            return ToolResult.failure(call.id(), call.toolName(), outcome.errorMessage());
        }

        String resultJson = outcome.resultJson() == null ? "{}" : outcome.resultJson();
        if (resultJson.getBytes(StandardCharsets.UTF_8).length > maxResultSizeBytes) {
            log.warn(
                    "Tool result exceeded the maximum allowed size toolName={} agentId={} requestId={}",
                    call.toolName(),
                    context.agentId(),
                    context.requestId());
            return ToolResult.failure(call.id(), call.toolName(), "Tool result exceeded the maximum allowed size");
        }

        log.info(
                "Tool execution completed toolName={} success=true durationMs={} agentId={} requestId={}",
                call.toolName(),
                durationMs,
                context.agentId(),
                context.requestId());
        return ToolResult.success(call.id(), call.toolName(), resultJson);
    }
}
