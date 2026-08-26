package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.aiagent.platform.voice.PendingTransferRegistry;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class TransferToHumanToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext context(UUID conversationId) {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), conversationId, "voice:15551234567", "req-1");
    }

    @Test
    void requestingATransferRegistersItForTheTrustedConversationId() {
        PendingTransferRegistry registry = new PendingTransferRegistry();
        TransferToHumanTool tool = new TransferToHumanTool(registry, objectMapper, mock(com.aiagent.platform.analytics.OutcomeEventService.class));
        UUID conversationId = UUID.randomUUID();
        var arguments = objectMapper.readTree("{\"reason\":\"customer asked for a human\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, context(conversationId));

        assertThat(outcome.success()).isTrue();
        assertThat(registry.consume(conversationId)).contains("customer asked for a human");
    }

    @Test
    void aMissingReasonStillRegistersAGenericTransferRequest() {
        PendingTransferRegistry registry = new PendingTransferRegistry();
        TransferToHumanTool tool = new TransferToHumanTool(registry, objectMapper, mock(com.aiagent.platform.analytics.OutcomeEventService.class));
        UUID conversationId = UUID.randomUUID();
        var arguments = objectMapper.readTree("{}");

        tool.execute(arguments, context(conversationId));

        assertThat(registry.consume(conversationId)).isPresent();
    }

    @Test
    void consumingIsOneTimeOnly() {
        PendingTransferRegistry registry = new PendingTransferRegistry();
        UUID conversationId = UUID.randomUUID();
        registry.requestTransfer(conversationId, "reason");

        assertThat(registry.consume(conversationId)).isPresent();
        assertThat(registry.consume(conversationId)).isEmpty();
    }
}
