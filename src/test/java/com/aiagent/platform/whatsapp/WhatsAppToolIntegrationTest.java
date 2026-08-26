package com.aiagent.platform.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.memory.AgentMemory;
import com.aiagent.platform.memory.MemorySubjectRef;
import com.aiagent.platform.memory.MemorySubjectType;
import com.aiagent.platform.memory.MemoryService;
import com.aiagent.platform.memory.MemoryType;
import com.aiagent.platform.memory.MemoryUpsertResult;
import com.aiagent.platform.tool.ForgetMemoryTool;
import com.aiagent.platform.tool.SaveMemoryTool;
import com.aiagent.platform.tool.ToolExecutionContext;
import com.aiagent.platform.tool.ToolExecutionOutcome;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * WhatsApp must be able to use every tool already enabled for an agent with NO tool containing
 * web-widget-specific logic (see the phase's explicit section 19 requirement). Every tool already
 * only depends on {@link ToolExecutionContext}, which is entirely channel-agnostic -- this proves
 * the one place that WAS implicitly web-specific ({@link SaveMemoryTool}/{@link ForgetMemoryTool}
 * hardcoding {@link MemorySubjectRef#webVisitor}) now correctly branches via {@link
 * MemorySubjectRef#fromVisitorId} to produce a {@link MemorySubjectType#WHATSAPP_PHONE} subject
 * for a WhatsApp-derived visitor id, while an ordinary web visitor id is completely unaffected.
 */
class WhatsAppToolIntegrationTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext whatsAppContext(String phone) {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "whatsapp:" + phone, "req-1");
    }

    private ToolExecutionContext webContext() {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "some-random-web-visitor-token", "req-1");
    }

    private AgentMemory fakeMemory(MemoryType type, String key, String value) {
        AgentMemory memory = new AgentMemory();
        memory.setMemoryType(type);
        memory.setKey(key);
        memory.setValue(value);
        return memory;
    }

    @Test
    void saveMemoryOverWhatsAppProducesAWhatsAppPhoneSubjectDerivedFromTheTrustedConversationIdentity() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = whatsAppContext("15551234567");
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenReturn(new MemoryUpsertResult(fakeMemory(MemoryType.PREFERENCE, "budget", "80 lakh"), true, null));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\",\"value\":\"80 lakh\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context);

        assertThat(outcome.success()).isTrue();
        verify(memoryService).saveMemory(
                eq(context.organizationId()), eq(context.agentId()),
                eq(new MemorySubjectRef(MemorySubjectType.WHATSAPP_PHONE, "15551234567")),
                eq(MemoryType.PREFERENCE), eq("budget"), eq("80 lakh"));
    }

    @Test
    void saveMemoryOverTheWebChannelStillProducesTheOriginalWebVisitorSubjectUnchanged() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = webContext();
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenReturn(new MemoryUpsertResult(fakeMemory(MemoryType.PREFERENCE, "budget", "80 lakh"), true, null));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\",\"value\":\"80 lakh\"}");

        tool.execute(arguments, context);

        verify(memoryService).saveMemory(
                eq(context.organizationId()), eq(context.agentId()),
                eq(MemorySubjectRef.webVisitor("some-random-web-visitor-token")),
                eq(MemoryType.PREFERENCE), eq("budget"), eq("80 lakh"));
    }

    @Test
    void forgetMemoryOverWhatsAppAlsoUsesTheWhatsAppPhoneSubject() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = whatsAppContext("15559876543");
        when(memoryService.deleteMemory(any(), any(), any(), any())).thenReturn(1);
        ForgetMemoryTool tool = new ForgetMemoryTool(memoryService, objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context);

        assertThat(outcome.success()).isTrue();
        verify(memoryService).deleteMemory(
                eq(context.agentId()), eq(new MemorySubjectRef(MemorySubjectType.WHATSAPP_PHONE, "15559876543")),
                eq(MemoryType.PREFERENCE), eq("budget"));
    }

    @Test
    void thePhoneNumberUsedForTheMemorySubjectComesOnlyFromTheTrustedContextNeverFromToolArguments() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = whatsAppContext("15551234567");
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenReturn(new MemoryUpsertResult(fakeMemory(MemoryType.PREFERENCE, "k", "v"), true, null));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        // A forged "visitorId"/"phone" field in the model-supplied arguments must be ignored entirely.
        var arguments = objectMapper.readTree(
                "{\"memoryType\":\"PREFERENCE\",\"key\":\"k\",\"value\":\"v\",\"visitorId\":\"whatsapp:9999999999\",\"phone\":\"9999999999\"}");

        tool.execute(arguments, context);

        verify(memoryService).saveMemory(
                any(), any(), eq(new MemorySubjectRef(MemorySubjectType.WHATSAPP_PHONE, "15551234567")), any(), any(), any());
    }
}
