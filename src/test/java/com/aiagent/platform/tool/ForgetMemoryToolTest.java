package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.memory.MemorySubjectRef;
import com.aiagent.platform.memory.MemoryService;
import com.aiagent.platform.memory.MemoryType;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Plain unit test -- no Spring context, {@link MemoryService} mocked. Same trust boundary as {@code SaveMemoryToolTest}: the subject always comes from {@link ToolExecutionContext#visitorId()}. */
class ForgetMemoryToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext context() {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "visitor-1", "req-1");
    }

    @Test
    void forgettingASpecificFactDeletesOnlyThatKeyForTheTrustedSubject() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = context();
        when(memoryService.deleteMemory(any(), any(), any(), any())).thenReturn(1);
        ForgetMemoryTool tool = new ForgetMemoryTool(memoryService, objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context);

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"forgotten\":true");
        verify(memoryService).deleteMemory(
                eq(context.agentId()), eq(MemorySubjectRef.webVisitor("visitor-1")), eq(MemoryType.PREFERENCE), eq("budget"));
    }

    @Test
    void forgettingANonExistentFactReportsFalseRatherThanFailing() {
        MemoryService memoryService = mock(MemoryService.class);
        when(memoryService.deleteMemory(any(), any(), any(), any())).thenReturn(0);
        ForgetMemoryTool tool = new ForgetMemoryTool(memoryService, objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"forgotten\":false");
    }

    @Test
    void omittingBothMemoryTypeAndKeyForgetsEverythingForThisSubject() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = context();
        when(memoryService.deleteAllMemory(any(), any())).thenReturn(3);
        ForgetMemoryTool tool = new ForgetMemoryTool(memoryService, objectMapper);
        var arguments = objectMapper.readTree("{}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context);

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"count\":3");
        verify(memoryService).deleteAllMemory(eq(context.agentId()), eq(MemorySubjectRef.webVisitor("visitor-1")));
        verify(memoryService, never()).deleteMemory(any(), any(), any(), any());
    }

    @Test
    void providingOnlyOneOfMemoryTypeOrKeyFailsSafelyWithoutDeletingAnything() {
        MemoryService memoryService = mock(MemoryService.class);
        ForgetMemoryTool tool = new ForgetMemoryTool(memoryService, objectMapper);
        var arguments = objectMapper.readTree("{\"key\":\"budget\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isFalse();
        verify(memoryService, never()).deleteMemory(any(), any(), any(), any());
        verify(memoryService, never()).deleteAllMemory(any(), any());
    }

    @Test
    void anInvalidMemoryTypeFailsSafely() {
        MemoryService memoryService = mock(MemoryService.class);
        ForgetMemoryTool tool = new ForgetMemoryTool(memoryService, objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"NOT_A_TYPE\",\"key\":\"budget\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isFalse();
        verify(memoryService, never()).deleteMemory(any(), any(), any(), any());
    }
}
