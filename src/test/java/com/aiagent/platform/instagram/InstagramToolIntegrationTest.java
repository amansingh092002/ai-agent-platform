package com.aiagent.platform.instagram;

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
 * Instagram must be able to use every tool already enabled for an agent with NO tool containing
 * Instagram-specific logic (see the phase's explicit section 13/17 requirements). Every tool
 * already only depends on {@link ToolExecutionContext}, which is entirely channel-agnostic --
 * this proves {@link SaveMemoryTool}/{@link ForgetMemoryTool} correctly branch via {@link
 * MemorySubjectRef#fromVisitorId} to produce a {@link MemorySubjectType#INSTAGRAM_USER} subject
 * for an Instagram-derived visitor id, while an ordinary web visitor id is completely unaffected.
 * Mirrors {@code WhatsAppToolIntegrationTest} exactly.
 */
class InstagramToolIntegrationTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext instagramContext(String externalUserId) {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "instagram:" + externalUserId, "req-1");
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
    void saveMemoryOverInstagramProducesAnInstagramUserSubjectDerivedFromTheTrustedConversationIdentity() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = instagramContext("customer-igsid-1");
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenReturn(new MemoryUpsertResult(fakeMemory(MemoryType.PREFERENCE, "budget", "80 lakh"), true, null));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\",\"value\":\"80 lakh\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context);

        assertThat(outcome.success()).isTrue();
        verify(memoryService).saveMemory(
                eq(context.organizationId()), eq(context.agentId()),
                eq(new MemorySubjectRef(MemorySubjectType.INSTAGRAM_USER, "customer-igsid-1")),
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
    void forgetMemoryOverInstagramAlsoUsesTheInstagramUserSubject() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = instagramContext("customer-igsid-2");
        when(memoryService.deleteMemory(any(), any(), any(), any())).thenReturn(1);
        ForgetMemoryTool tool = new ForgetMemoryTool(memoryService, objectMapper);
        var arguments = objectMapper.readTree("{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context);

        assertThat(outcome.success()).isTrue();
        verify(memoryService).deleteMemory(
                eq(context.agentId()), eq(new MemorySubjectRef(MemorySubjectType.INSTAGRAM_USER, "customer-igsid-2")),
                eq(MemoryType.PREFERENCE), eq("budget"));
    }

    @Test
    void theExternalUserIdUsedForTheMemorySubjectComesOnlyFromTheTrustedContextNeverFromToolArguments() {
        MemoryService memoryService = mock(MemoryService.class);
        ToolExecutionContext context = instagramContext("customer-igsid-3");
        when(memoryService.saveMemory(any(), any(), any(), any(), any(), any()))
                .thenReturn(new MemoryUpsertResult(fakeMemory(MemoryType.PREFERENCE, "k", "v"), true, null));
        SaveMemoryTool tool = new SaveMemoryTool(memoryService, com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), objectMapper);
        // A forged "visitorId"/"externalUserId" field in the model-supplied arguments must be ignored entirely.
        var arguments = objectMapper.readTree(
                "{\"memoryType\":\"PREFERENCE\",\"key\":\"k\",\"value\":\"v\",\"visitorId\":\"instagram:forged-id\",\"externalUserId\":\"forged-id\"}");

        tool.execute(arguments, context);

        verify(memoryService).saveMemory(
                any(), any(), eq(new MemorySubjectRef(MemorySubjectType.INSTAGRAM_USER, "customer-igsid-3")), any(), any(), any());
    }
}
