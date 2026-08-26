package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.email.EmailMessage;
import com.aiagent.platform.email.EmailProvider;
import com.aiagent.platform.email.EmailSendResult;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain unit test -- no Spring context, {@link EmailProvider} mocked. Mirrors {@code
 * LeadCaptureToolTest}: proves {@link SendEmailTool}'s own input validation (a plausible single
 * recipient, non-blank subject/body, length caps, no embedded CR/LF) and that a provider failure
 * or unexpected exception never propagates as anything other than a safe {@link
 * ToolExecutionOutcome#failure}.
 */
class EmailToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext trustedContext() {
        return new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "visitor-1", "req-1");
    }

    private SendEmailTool tool(EmailProvider emailProvider) {
        return new SendEmailTool(emailProvider, objectMapper, mock(com.aiagent.platform.analytics.OutcomeEventService.class), 200, 5000);
    }

    @Test
    void aValidRequestSendsTheEmailAndReturnsSuccess() {
        EmailProvider emailProvider = mock(EmailProvider.class);
        when(emailProvider.sendEmail(any())).thenReturn(EmailSendResult.ok());

        var arguments = objectMapper.readTree("{\"recipient\":\"jane@example.com\",\"subject\":\"Brochure\",\"body\":\"Here it is.\"}");
        ToolExecutionOutcome outcome = tool(emailProvider).execute(arguments, trustedContext());

        assertThat(outcome.success()).isTrue();
        verify(emailProvider).sendEmail(new EmailMessage("jane@example.com", "Brochure", "Here it is."));
    }

    @Test
    void aDryRunContextNeverCallsTheRealEmailProviderAndReturnsASimulatedResult() {
        EmailProvider emailProvider = mock(EmailProvider.class);
        var arguments = objectMapper.readTree("{\"recipient\":\"jane@example.com\",\"subject\":\"Brochure\",\"body\":\"Here it is.\"}");
        ToolExecutionContext dryRunContext =
                new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "visitor-1", "req-1", true);

        ToolExecutionOutcome outcome = tool(emailProvider).execute(arguments, dryRunContext);

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"simulated\":true");
        verify(emailProvider, never()).sendEmail(any());
    }

    @Test
    void aMalformedRecipientIsRejectedWithoutCallingTheProvider() {
        EmailProvider emailProvider = mock(EmailProvider.class);
        var arguments = objectMapper.readTree("{\"recipient\":\"not-an-email\",\"subject\":\"Hi\",\"body\":\"Body\"}");

        ToolExecutionOutcome outcome = tool(emailProvider).execute(arguments, trustedContext());

        assertThat(outcome.success()).isFalse();
        verify(emailProvider, never()).sendEmail(any());
    }

    @Test
    void aRecipientContainingAnEmbeddedNewlineIsRejectedAsHeaderInjectionDefenseInDepth() {
        EmailProvider emailProvider = mock(EmailProvider.class);
        var arguments = objectMapper.readTree(
                "{\"recipient\":\"jane@example.com\\r\\nBcc: attacker@evil.com\",\"subject\":\"Hi\",\"body\":\"Body\"}");

        ToolExecutionOutcome outcome = tool(emailProvider).execute(arguments, trustedContext());

        assertThat(outcome.success()).isFalse();
        verify(emailProvider, never()).sendEmail(any());
    }

    @Test
    void aBlankSubjectIsRejected() {
        EmailProvider emailProvider = mock(EmailProvider.class);
        var arguments = objectMapper.readTree("{\"recipient\":\"jane@example.com\",\"subject\":\"  \",\"body\":\"Body\"}");

        ToolExecutionOutcome outcome = tool(emailProvider).execute(arguments, trustedContext());

        assertThat(outcome.success()).isFalse();
        verify(emailProvider, never()).sendEmail(any());
    }

    @Test
    void anOversizedSubjectIsRejected() {
        SendEmailTool tool = new SendEmailTool(mock(EmailProvider.class), objectMapper, mock(com.aiagent.platform.analytics.OutcomeEventService.class), 10, 5000);
        var arguments = objectMapper.readTree("{\"recipient\":\"jane@example.com\",\"subject\":\"This subject is far too long\",\"body\":\"Body\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext());

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).contains("10 characters");
    }

    @Test
    void anOversizedBodyIsRejected() {
        SendEmailTool tool = new SendEmailTool(mock(EmailProvider.class), objectMapper, mock(com.aiagent.platform.analytics.OutcomeEventService.class), 200, 10);
        var arguments = objectMapper.readTree("{\"recipient\":\"jane@example.com\",\"subject\":\"Hi\",\"body\":\"This body is far too long for the cap\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext());

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).contains("10 characters");
    }

    @Test
    void aProviderFailureIsRelayedAsASafeFailure() {
        EmailProvider emailProvider = mock(EmailProvider.class);
        when(emailProvider.sendEmail(any())).thenReturn(EmailSendResult.failure("Sending the email failed. Please try again later."));
        var arguments = objectMapper.readTree("{\"recipient\":\"jane@example.com\",\"subject\":\"Hi\",\"body\":\"Body\"}");

        ToolExecutionOutcome outcome = tool(emailProvider).execute(arguments, trustedContext());

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).isEqualTo("Sending the email failed. Please try again later.");
    }

    @Test
    void anUnexpectedExceptionFromTheProviderNeverPropagatesAndBecomesASafeFailure() {
        EmailProvider emailProvider = mock(EmailProvider.class);
        when(emailProvider.sendEmail(any())).thenThrow(new RuntimeException("connection refused: internal detail"));
        var arguments = objectMapper.readTree("{\"recipient\":\"jane@example.com\",\"subject\":\"Hi\",\"body\":\"Body\"}");

        ToolExecutionOutcome outcome = tool(emailProvider).execute(arguments, trustedContext());

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).doesNotContain("internal detail").doesNotContain("connection refused");
    }

    @Test
    void metadataClassifiesThisAsHighRiskCommunication() {
        ToolMetadata metadata = tool(mock(EmailProvider.class)).metadata();

        assertThat(metadata.category()).isEqualTo(ToolCategory.COMMUNICATION);
        assertThat(metadata.riskLevel()).isEqualTo(ToolRiskLevel.HIGH_RISK);
    }
}
