package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.aiagent.platform.voice.DoNotCallEntryRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Covers the phase's explicit "the phone number is derived exclusively from the trusted context, never from spoken content" requirement. */
class RecordDoNotCallToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void recordsTheOptOutUsingThePhoneDerivedFromAVoiceVisitorId() {
        DoNotCallEntryRepository repository = mock(DoNotCallEntryRepository.class);
        RecordDoNotCallTool tool = new RecordDoNotCallTool(repository, objectMapper);
        ToolExecutionContext context = new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "voice:15551234567", "req-1");

        ToolExecutionOutcome outcome = tool.execute(objectMapper.readTree("{}"), context);

        assertThat(outcome.success()).isTrue();
        verify(repository).insertIfAbsent(eq(context.organizationId()), eq("15551234567"), any());
    }

    @Test
    void recordsTheOptOutUsingThePhoneDerivedFromAWhatsAppVisitorId() {
        DoNotCallEntryRepository repository = mock(DoNotCallEntryRepository.class);
        RecordDoNotCallTool tool = new RecordDoNotCallTool(repository, objectMapper);
        ToolExecutionContext context = new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "whatsapp:15559876543", "req-1");

        tool.execute(objectMapper.readTree("{}"), context);

        verify(repository).insertIfAbsent(eq(context.organizationId()), eq("15559876543"), any());
    }

    @Test
    void isNotAvailableOnANonCallingChannelAndNeverTouchesTheRepository() {
        DoNotCallEntryRepository repository = mock(DoNotCallEntryRepository.class);
        RecordDoNotCallTool tool = new RecordDoNotCallTool(repository, objectMapper);
        ToolExecutionContext context = new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "some-random-web-visitor-token", "req-1");

        ToolExecutionOutcome outcome = tool.execute(objectMapper.readTree("{}"), context);

        assertThat(outcome.success()).isFalse();
        verifyNoInteractions(repository);
    }

    @Test
    void aForgedPhoneFieldInArgumentsIsIgnored() {
        DoNotCallEntryRepository repository = mock(DoNotCallEntryRepository.class);
        RecordDoNotCallTool tool = new RecordDoNotCallTool(repository, objectMapper);
        ToolExecutionContext context = new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "voice:15551234567", "req-1");

        tool.execute(objectMapper.readTree("{\"phoneNumber\":\"19999999999\"}"), context);

        verify(repository).insertIfAbsent(eq(context.organizationId()), eq("15551234567"), any());
    }
}
