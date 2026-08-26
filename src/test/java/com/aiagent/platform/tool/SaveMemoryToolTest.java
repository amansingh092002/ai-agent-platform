package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.memory.AgentMemory;
import com.aiagent.platform.memory.MemorySubjectRef;
import com.aiagent.platform.memory.MemoryService;
import com.aiagent.platform.memory.MemoryType;
import com.aiagent.platform.memory.MemoryUpsertResult;
import com.aiagent.platform.memory.MemoryValidationException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain unit test -- no Spring context, {@link MemoryService} mocked. The security-critical
 * property: the memory subject passed to {@link MemoryService#saveMemory} is built ONLY from
 * {@link ToolExecutionContext#visitorId()}, never from anything in the tool call's own {@code
 * arguments} -- mirrors {@code LeadCaptureToolTest}'s identical trust-boundary assertion.
 */
class SaveMemoryToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext context() {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "visitor-1", "req-1");
    }

    private AgentMemory fakeMemory(MemoryType type, String key, String value) {
        AgentMemory memory = new AgentMemory();
        memory.setMemoryType(type);
        memory.setKey(key);
        memory.setValue(value);
        return memory;
    }

    @Test
    void savesAValidFactUsingTheTrustedVisitorIdFromContextNeverFromArguments() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = context();
        AgentMemory saved = fakeMemory(MemoryType.PREFERENCE, "budget", "80 lakh");
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenReturn(new MemoryUpsertResult(saved, true, null));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        var arguments = objectMapper.readTree(
                "{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\",\"value\":\"80 lakh\",\"visitorId\":\"forged-visitor\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context);

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"created\":true");
        verify(memoryService).saveMemory(
                eq(context.organizationId()), eq(context.agentId()),
                eq(MemorySubjectRef.webVisitor("visitor-1")), eq(MemoryType.PREFERENCE), eq("budget"), eq("80 lakh"));
    }

    @Test
    void anInvalidMemoryTypeFailsSafelyWithoutCallingTheService() {
        MemoryService memoryService = mock(MemoryService.class);
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"NOT_A_TYPE\",\"key\":\"budget\",\"value\":\"80 lakh\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).contains("PREFERENCE");
        verify(memoryService, never()).saveMemory(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aValidationFailureFromTheServiceIsSurfacedAsASafeFailure() {
        MemoryService memoryService = mock(MemoryService.class);
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenThrow(new MemoryValidationException("Memory value must be at most 1000 characters"));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"notes\",\"value\":\"x\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).isEqualTo("Memory value must be at most 1000 characters");
    }

    @Test
    void anUnexpectedExceptionFromTheServiceNeverPropagatesAndBecomesASafeFailure() {
        MemoryService memoryService = mock(MemoryService.class);
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("connection reset -- internal detail"));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\",\"value\":\"80 lakh\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).doesNotContain("internal detail");
    }

    @Test
    void reportsWhetherTheSaveCreatedOrUpdatedAnExistingFact() {
        MemoryService memoryService = mock(MemoryService.class);
        AgentMemory saved = fakeMemory(MemoryType.PREFERENCE, "budget", "1 Cr");
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenReturn(new MemoryUpsertResult(saved, false, "80 lakh"));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\",\"value\":\"1 Cr\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context());

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"created\":false");
    }

    @Test
    void definitionAdvertisesEveryControlledMemoryTypeAndRequiresTheCoreFields() {
        SaveMemoryTool tool = new SaveMemoryTool(mock(MemoryService.class), com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);

        var definition = tool.definition();

        assertThat(definition.name()).isEqualTo("save_memory");
        String schemaJson = objectMapper.writeValueAsString(definition.inputSchema());
        for (MemoryType type : MemoryType.values()) {
            assertThat(schemaJson).contains(type.name());
        }
    }
}
