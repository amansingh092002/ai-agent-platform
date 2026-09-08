package com.aiagent.platform.common.web;

import com.aiagent.platform.agent.AgentArchivedException;
import com.aiagent.platform.approval.ApprovalNotActionableException;
import com.aiagent.platform.approval.ApprovalNotFoundException;
import com.aiagent.platform.billing.BillingCustomerNotFoundException;
import com.aiagent.platform.billing.BillingNotConfiguredException;
import com.aiagent.platform.billing.InvalidBillingPlanException;
import com.aiagent.platform.billing.InvalidStripeWebhookSignatureException;
import com.aiagent.platform.billing.PlanLimitExceededException;
import com.aiagent.platform.billing.StripeIntegrationException;
import com.aiagent.platform.calendar.CalendarConnectionNotFoundException;
import com.aiagent.platform.calendar.CalendarEncryptionNotConfiguredException;
import com.aiagent.platform.calendar.CalendarNotAccessibleException;
import com.aiagent.platform.calendar.CalendarReauthRequiredException;
import com.aiagent.platform.calendar.GoogleCalendarIntegrationException;
import com.aiagent.platform.calendar.GoogleCalendarNotConfiguredException;
import com.aiagent.platform.crm.CrmConnectionNotFoundException;
import com.aiagent.platform.crm.CrmEncryptionNotConfiguredException;
import com.aiagent.platform.crm.CrmIntegrationException;
import com.aiagent.platform.crm.CrmNotConfiguredException;
import com.aiagent.platform.crm.CrmReauthRequiredException;
import com.aiagent.platform.email.EmailValidationException;
import com.aiagent.platform.evaluation.EvaluationCaseNotFoundException;
import com.aiagent.platform.evaluation.EvaluationDatasetNotFoundException;
import com.aiagent.platform.evaluation.EvaluationRunNotFoundException;
import com.aiagent.platform.evaluation.EvaluationResultNotFoundException;
import com.aiagent.platform.integration.InvalidOAuthStateException;
import com.aiagent.platform.trace.TraceNotFoundException;
import com.aiagent.platform.trace.TraceReplayNotAvailableException;
import com.aiagent.platform.agent.AgentNotActiveException;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.template.AgentTemplateNotFoundException;
import com.aiagent.platform.appointment.AppointmentNotFoundException;
import com.aiagent.platform.lead.LeadNotFoundException;
import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.auth.DuplicateEmailException;
import com.aiagent.platform.auth.DuplicateUsernameException;
import com.aiagent.platform.auth.InvalidCredentialsException;
import com.aiagent.platform.auth.InvalidRefreshTokenException;
import com.aiagent.platform.auth.InvalidResetTokenException;
import com.aiagent.platform.admin.InvalidInvitationTokenException;
import com.aiagent.platform.auth.PlatformAccessDeniedException;
import com.aiagent.platform.conversation.ConversationNotFoundException;
import com.aiagent.platform.knowledge.DocumentProcessingException;
import com.aiagent.platform.memory.MemoryNotFoundException;
import com.aiagent.platform.memory.MemoryValidationException;
import com.aiagent.platform.knowledge.DocumentTooLargeException;
import com.aiagent.platform.knowledge.DuplicateDocumentException;
import com.aiagent.platform.knowledge.KnowledgeBaseNotFoundException;
import com.aiagent.platform.knowledge.KnowledgeDocumentNotFoundException;
import com.aiagent.platform.knowledge.UnsupportedDocumentTypeException;
import com.aiagent.platform.knowledge.embedding.EmbeddingProviderException;
import com.aiagent.platform.llm.LlmProviderException;
import com.aiagent.platform.llm.LlmQuotaExceededException;
import com.aiagent.platform.tool.AgentToolLoopLimitExceededException;
import com.aiagent.platform.tool.ToolArgumentValidationException;
import com.aiagent.platform.tool.ToolNotFoundException;
import com.aiagent.platform.organization.InvalidRoleAssignmentException;
import com.aiagent.platform.organization.OrganizationAccessDeniedException;
import com.aiagent.platform.organization.OrganizationConflictException;
import com.aiagent.platform.organization.OrganizationNotFoundException;
import com.aiagent.platform.voice.DoNotCallException;
import com.aiagent.platform.voice.InvalidTelephonySignatureException;
import com.aiagent.platform.voice.InvalidVoiceAgentAssignmentException;
import com.aiagent.platform.voice.OutboundCallPolicyViolationException;
import com.aiagent.platform.voice.VoiceConnectionNotFoundException;
import com.aiagent.platform.voice.VoiceIntegrationException;
import com.aiagent.platform.voice.VoiceNotConfiguredException;
import com.aiagent.platform.voice.VoiceSessionNotFoundException;
import com.aiagent.platform.instagram.InstagramConnectionNotFoundException;
import com.aiagent.platform.instagram.InstagramEncryptionNotConfiguredException;
import com.aiagent.platform.instagram.InstagramIntegrationException;
import com.aiagent.platform.instagram.InstagramNotConfiguredException;
import com.aiagent.platform.instagram.InvalidInstagramAgentAssignmentException;
import com.aiagent.platform.instagram.InvalidInstagramWebhookSignatureException;
import com.aiagent.platform.whatsapp.InvalidWhatsAppAgentAssignmentException;
import com.aiagent.platform.whatsapp.InvalidWhatsAppWebhookSignatureException;
import com.aiagent.platform.whatsapp.WhatsAppConnectionNotFoundException;
import com.aiagent.platform.whatsapp.WhatsAppEncryptionNotConfiguredException;
import com.aiagent.platform.whatsapp.WhatsAppIntegrationException;
import com.aiagent.platform.whatsapp.WhatsAppNotConfiguredException;
import com.aiagent.platform.widget.WidgetNotFoundException;
import com.aiagent.platform.widget.WidgetOriginNotAllowedException;
import com.aiagent.platform.customer360.CustomerNotFoundException;
import com.aiagent.platform.journey.InvalidJourneyDefinitionException;
import com.aiagent.platform.journey.InvalidLeadIntakeAgentAssignmentException;
import com.aiagent.platform.journey.InvalidLeadIntakeCredentialException;
import com.aiagent.platform.journey.JourneyExecutionNotFoundException;
import com.aiagent.platform.journey.JourneyNotFoundException;
import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Centralized REST exception handling. Maps known domain exceptions to appropriate HTTP
 * statuses with safe, generic messages; never leaks internal exception details or stack
 * traces to the client. Intended to be extended with further {@code @ExceptionHandler}
 * methods as future modules are added, rather than duplicated per-module.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(DuplicateUsernameException.class)
    public ResponseEntity<ApiError> handleDuplicateUsername(DuplicateUsernameException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(DuplicateEmailException.class)
    public ResponseEntity<ApiError> handleDuplicateEmail(DuplicateEmailException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ApiError> handleInvalidCredentials(InvalidCredentialsException ex) {
        return build(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ResponseEntity<ApiError> handleInvalidRefreshToken(InvalidRefreshTokenException ex) {
        return build(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(InvalidResetTokenException.class)
    public ResponseEntity<ApiError> handleInvalidResetToken(InvalidResetTokenException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(PlatformAccessDeniedException.class)
    public ResponseEntity<ApiError> handlePlatformAccessDenied(PlatformAccessDeniedException ex) {
        return build(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(InvalidInvitationTokenException.class)
    public ResponseEntity<ApiError> handleInvalidInvitationToken(InvalidInvitationTokenException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(OrganizationNotFoundException.class)
    public ResponseEntity<ApiError> handleOrganizationNotFound(OrganizationNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(OrganizationAccessDeniedException.class)
    public ResponseEntity<ApiError> handleOrganizationAccessDenied(OrganizationAccessDeniedException ex) {
        return build(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(OrganizationConflictException.class)
    public ResponseEntity<ApiError> handleOrganizationConflict(OrganizationConflictException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(InvalidRoleAssignmentException.class)
    public ResponseEntity<ApiError> handleInvalidRoleAssignment(InvalidRoleAssignmentException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(AgentNotFoundException.class)
    public ResponseEntity<ApiError> handleAgentNotFound(AgentNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(LeadNotFoundException.class)
    public ResponseEntity<ApiError> handleLeadNotFound(LeadNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(AppointmentNotFoundException.class)
    public ResponseEntity<ApiError> handleAppointmentNotFound(AppointmentNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(AgentTemplateNotFoundException.class)
    public ResponseEntity<ApiError> handleAgentTemplateNotFound(AgentTemplateNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(AgentNotActiveException.class)
    public ResponseEntity<ApiError> handleAgentNotActive(AgentNotActiveException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(AgentArchivedException.class)
    public ResponseEntity<ApiError> handleAgentArchived(AgentArchivedException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(LlmQuotaExceededException.class)
    public ResponseEntity<ApiError> handleLlmQuotaExceeded(LlmQuotaExceededException ex) {
        return build(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage(), LlmQuotaExceededException.ERROR_CODE);
    }

    @ExceptionHandler(LlmProviderException.class)
    public ResponseEntity<ApiError> handleLlmProviderException(LlmProviderException ex) {
        return build(HttpStatus.BAD_GATEWAY, "The AI provider request failed");
    }

    /** The tool-calling loop never converged to a final answer within its configured step limit -- same safe-502 family as {@link LlmProviderException}, since from the client's perspective this is the same kind of "the AI side could not complete this request" failure. */
    @ExceptionHandler(AgentToolLoopLimitExceededException.class)
    public ResponseEntity<ApiError> handleAgentToolLoopLimitExceeded(AgentToolLoopLimitExceededException ex) {
        return build(HttpStatus.BAD_GATEWAY, "The AI agent could not complete this request. Please try again or rephrase your message.");
    }

    /** Reachable only from {@code AgentToolService} (a configuration request naming an unregistered tool) -- {@code ToolExecutor} handles this same exception type internally at execution time and never lets it reach here. */
    @ExceptionHandler(ToolNotFoundException.class)
    public ResponseEntity<ApiError> handleToolNotFound(ToolNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /** Reachable only from {@code AgentToolService} (invalid tool configuration submitted through the Tools API) -- {@code ToolExecutor} handles this same exception type internally at execution time and never lets it reach here. */
    @ExceptionHandler(ToolArgumentValidationException.class)
    public ResponseEntity<ApiError> handleToolArgumentValidation(ToolArgumentValidationException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(ApprovalNotFoundException.class)
    public ResponseEntity<ApiError> handleApprovalNotFound(ApprovalNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /** Covers both "already decided" (a second admin's click) and "expired" -- see the exception's own Javadoc; 409 matches {@link OptimisticLockingFailureException}'s treatment below, since both mean "this changed under you, reload and reconsider." */
    @ExceptionHandler(ApprovalNotActionableException.class)
    public ResponseEntity<ApiError> handleApprovalNotActionable(ApprovalNotActionableException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(InvalidOAuthStateException.class)
    public ResponseEntity<ApiError> handleInvalidOAuthState(InvalidOAuthStateException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(CalendarConnectionNotFoundException.class)
    public ResponseEntity<ApiError> handleCalendarConnectionNotFound(CalendarConnectionNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(CalendarNotAccessibleException.class)
    public ResponseEntity<ApiError> handleCalendarNotAccessible(CalendarNotAccessibleException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(CalendarReauthRequiredException.class)
    public ResponseEntity<ApiError> handleCalendarReauthRequired(CalendarReauthRequiredException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** Never at application startup -- see the exception's own Javadoc -- so this can only fire from an actual request; mapped as a server-side configuration problem, not caller error. */
    @ExceptionHandler({GoogleCalendarNotConfiguredException.class, CalendarEncryptionNotConfiguredException.class})
    public ResponseEntity<ApiError> handleGoogleCalendarNotConfigured(RuntimeException ex) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, "Google Calendar integration is not available right now");
    }

    /** {@link GoogleCalendarIntegrationException#getMessage()} is already a safe, normalized message -- never Google's raw response -- see the exception's own Javadoc. */
    @ExceptionHandler(GoogleCalendarIntegrationException.class)
    public ResponseEntity<ApiError> handleGoogleCalendarIntegrationFailure(GoogleCalendarIntegrationException ex) {
        HttpStatus status = switch (ex.getCategory()) {
            case AUTHORIZATION_FAILED -> HttpStatus.CONFLICT;
            case CALENDAR_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case PROVIDER_UNAVAILABLE, TIMEOUT -> HttpStatus.BAD_GATEWAY;
            case MALFORMED_RESPONSE, UNKNOWN -> HttpStatus.BAD_GATEWAY;
        };
        return build(status, ex.getMessage());
    }

    @ExceptionHandler(CrmConnectionNotFoundException.class)
    public ResponseEntity<ApiError> handleCrmConnectionNotFound(CrmConnectionNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(CrmReauthRequiredException.class)
    public ResponseEntity<ApiError> handleCrmReauthRequired(CrmReauthRequiredException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    /** Never at application startup -- see each exception's own Javadoc -- mapped as a server-side configuration problem, not caller error. Mirrors {@code handleGoogleCalendarNotConfigured} exactly. */
    @ExceptionHandler({CrmNotConfiguredException.class, CrmEncryptionNotConfiguredException.class})
    public ResponseEntity<ApiError> handleCrmNotConfigured(RuntimeException ex) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, "CRM integration is not available right now");
    }

    /** {@link CrmIntegrationException#getMessage()} is already a safe, normalized message -- never HubSpot's raw response -- see the exception's own Javadoc. Mirrors {@code handleGoogleCalendarIntegrationFailure} exactly. */
    @ExceptionHandler(CrmIntegrationException.class)
    public ResponseEntity<ApiError> handleCrmIntegrationFailure(CrmIntegrationException ex) {
        HttpStatus status = switch (ex.getCategory()) {
            case AUTHORIZATION_FAILED -> HttpStatus.CONFLICT;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case PROVIDER_UNAVAILABLE, TIMEOUT -> HttpStatus.BAD_GATEWAY;
            case MALFORMED_RESPONSE, UNKNOWN -> HttpStatus.BAD_GATEWAY;
        };
        return build(status, ex.getMessage());
    }

    @ExceptionHandler(EmailValidationException.class)
    public ResponseEntity<ApiError> handleEmailValidation(EmailValidationException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** Never at application startup -- see the exception's own Javadoc -- mapped as a server-side configuration problem, not caller error. Mirrors {@code handleCrmNotConfigured} exactly. */
    @ExceptionHandler(BillingNotConfiguredException.class)
    public ResponseEntity<ApiError> handleBillingNotConfigured(BillingNotConfiguredException ex) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
    }

    @ExceptionHandler(BillingCustomerNotFoundException.class)
    public ResponseEntity<ApiError> handleBillingCustomerNotFound(BillingCustomerNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(InvalidStripeWebhookSignatureException.class)
    public ResponseEntity<ApiError> handleInvalidStripeWebhookSignature(InvalidStripeWebhookSignatureException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** HTTP 402 Payment Required -- the semantically exact status for "your plan does not allow this," distinct from the RBAC 403 {@code OrganizationAccessDeniedException} produces (see {@code PlanLimitService}'s Javadoc: plan limitation is never a substitute for authorization, and vice versa). */
    @ExceptionHandler(PlanLimitExceededException.class)
    public ResponseEntity<ApiError> handlePlanLimitExceeded(PlanLimitExceededException ex) {
        return build(HttpStatus.PAYMENT_REQUIRED, ex.getMessage());
    }

    @ExceptionHandler(InvalidBillingPlanException.class)
    public ResponseEntity<ApiError> handleInvalidBillingPlan(InvalidBillingPlanException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** {@link StripeIntegrationException#getMessage()} is already a safe, normalized message -- never Stripe's raw response -- see the exception's own Javadoc. Mirrors {@code handleCrmIntegrationFailure} exactly. */
    @ExceptionHandler(StripeIntegrationException.class)
    public ResponseEntity<ApiError> handleStripeIntegrationFailure(StripeIntegrationException ex) {
        HttpStatus status = switch (ex.getCategory()) {
            case AUTHENTICATION_FAILED -> HttpStatus.SERVICE_UNAVAILABLE;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case PROVIDER_UNAVAILABLE, UNKNOWN -> HttpStatus.BAD_GATEWAY;
        };
        return build(status, ex.getMessage());
    }

    @ExceptionHandler(WhatsAppConnectionNotFoundException.class)
    public ResponseEntity<ApiError> handleWhatsAppConnectionNotFound(WhatsAppConnectionNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(InvalidWhatsAppAgentAssignmentException.class)
    public ResponseEntity<ApiError> handleInvalidWhatsAppAgentAssignment(InvalidWhatsAppAgentAssignmentException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** Never at application startup -- see each exception's own Javadoc -- mapped as a server-side configuration problem, not caller error. Mirrors {@code handleCrmNotConfigured} exactly. */
    @ExceptionHandler({WhatsAppNotConfiguredException.class, WhatsAppEncryptionNotConfiguredException.class})
    public ResponseEntity<ApiError> handleWhatsAppNotConfigured(RuntimeException ex) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, "WhatsApp integration is not available right now");
    }

    /** {@link WhatsAppIntegrationException#getMessage()} is already a safe, normalized message -- never Meta's raw response -- see the exception's own Javadoc. Mirrors {@code handleCrmIntegrationFailure} exactly. */
    @ExceptionHandler(WhatsAppIntegrationException.class)
    public ResponseEntity<ApiError> handleWhatsAppIntegrationFailure(WhatsAppIntegrationException ex) {
        HttpStatus status = switch (ex.getCategory()) {
            case AUTHORIZATION_FAILED -> HttpStatus.CONFLICT;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case PROVIDER_UNAVAILABLE, TIMEOUT -> HttpStatus.BAD_GATEWAY;
            case MALFORMED_RESPONSE, UNKNOWN -> HttpStatus.BAD_GATEWAY;
        };
        return build(status, ex.getMessage());
    }

    /** Mirrors {@code handleInvalidStripeWebhookSignature} exactly -- an unverifiable/invalid signature is safely rejected with 400, never silently accepted. */
    @ExceptionHandler(InvalidWhatsAppWebhookSignatureException.class)
    public ResponseEntity<ApiError> handleInvalidWhatsAppWebhookSignature(InvalidWhatsAppWebhookSignatureException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(InstagramConnectionNotFoundException.class)
    public ResponseEntity<ApiError> handleInstagramConnectionNotFound(InstagramConnectionNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(InvalidInstagramAgentAssignmentException.class)
    public ResponseEntity<ApiError> handleInvalidInstagramAgentAssignment(InvalidInstagramAgentAssignmentException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** Never at application startup -- see each exception's own Javadoc -- mapped as a server-side configuration problem, not caller error. Mirrors {@code handleWhatsAppNotConfigured} exactly. */
    @ExceptionHandler({InstagramNotConfiguredException.class, InstagramEncryptionNotConfiguredException.class})
    public ResponseEntity<ApiError> handleInstagramNotConfigured(RuntimeException ex) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, "Instagram integration is not available right now");
    }

    /** {@link InstagramIntegrationException#getMessage()} is already a safe, normalized message -- never Meta's raw response -- see the exception's own Javadoc. Mirrors {@code handleWhatsAppIntegrationFailure} exactly. */
    @ExceptionHandler(InstagramIntegrationException.class)
    public ResponseEntity<ApiError> handleInstagramIntegrationFailure(InstagramIntegrationException ex) {
        HttpStatus status = switch (ex.getCategory()) {
            case AUTHORIZATION_FAILED -> HttpStatus.CONFLICT;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case PROVIDER_UNAVAILABLE, TIMEOUT -> HttpStatus.BAD_GATEWAY;
            case MALFORMED_RESPONSE, UNKNOWN -> HttpStatus.BAD_GATEWAY;
        };
        return build(status, ex.getMessage());
    }

    /** Mirrors {@code handleInvalidWhatsAppWebhookSignature} exactly -- an unverifiable/invalid signature is safely rejected with 400, never silently accepted. */
    @ExceptionHandler(InvalidInstagramWebhookSignatureException.class)
    public ResponseEntity<ApiError> handleInvalidInstagramWebhookSignature(InvalidInstagramWebhookSignatureException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(VoiceConnectionNotFoundException.class)
    public ResponseEntity<ApiError> handleVoiceConnectionNotFound(VoiceConnectionNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(InvalidVoiceAgentAssignmentException.class)
    public ResponseEntity<ApiError> handleInvalidVoiceAgentAssignment(InvalidVoiceAgentAssignmentException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** Never at application startup -- mapped as a server-side configuration problem, not caller error. Mirrors {@code handleWhatsAppNotConfigured} exactly. */
    @ExceptionHandler(VoiceNotConfiguredException.class)
    public ResponseEntity<ApiError> handleVoiceNotConfigured(VoiceNotConfiguredException ex) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, "Voice integration is not available right now");
    }

    /** {@link VoiceIntegrationException#getMessage()} is already a safe, normalized message -- never the raw telephony provider response -- see the exception's own Javadoc. Mirrors {@code handleWhatsAppIntegrationFailure} exactly. */
    @ExceptionHandler(VoiceIntegrationException.class)
    public ResponseEntity<ApiError> handleVoiceIntegrationFailure(VoiceIntegrationException ex) {
        HttpStatus status = switch (ex.getCategory()) {
            case AUTHORIZATION_FAILED -> HttpStatus.CONFLICT;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case PROVIDER_UNAVAILABLE, TIMEOUT -> HttpStatus.BAD_GATEWAY;
            case MALFORMED_RESPONSE, UNKNOWN -> HttpStatus.BAD_GATEWAY;
        };
        return build(status, ex.getMessage());
    }

    /** Mirrors {@code handleInvalidWhatsAppWebhookSignature} exactly -- an unverifiable/invalid signature is safely rejected with 400, never silently accepted. */
    @ExceptionHandler(InvalidTelephonySignatureException.class)
    public ResponseEntity<ApiError> handleInvalidTelephonySignature(InvalidTelephonySignatureException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** A telephony webhook referenced a call/session id this application does not recognize -- see the exception's own Javadoc on why this is never treated as "must be a bug." */
    @ExceptionHandler(VoiceSessionNotFoundException.class)
    public ResponseEntity<ApiError> handleVoiceSessionNotFound(VoiceSessionNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(DoNotCallException.class)
    public ResponseEntity<ApiError> handleDoNotCall(DoNotCallException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(OutboundCallPolicyViolationException.class)
    public ResponseEntity<ApiError> handleOutboundCallPolicyViolation(OutboundCallPolicyViolationException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(MemoryNotFoundException.class)
    public ResponseEntity<ApiError> handleMemoryNotFound(MemoryNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(MemoryValidationException.class)
    public ResponseEntity<ApiError> handleMemoryValidation(MemoryValidationException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(ConversationNotFoundException.class)
    public ResponseEntity<ApiError> handleConversationNotFound(ConversationNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(WidgetNotFoundException.class)
    public ResponseEntity<ApiError> handleWidgetNotFound(WidgetNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(WidgetOriginNotAllowedException.class)
    public ResponseEntity<ApiError> handleWidgetOriginNotAllowed(WidgetOriginNotAllowedException ex) {
        return build(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(CustomerNotFoundException.class)
    public ResponseEntity<ApiError> handleCustomerNotFound(CustomerNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(JourneyNotFoundException.class)
    public ResponseEntity<ApiError> handleJourneyNotFound(JourneyNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(JourneyExecutionNotFoundException.class)
    public ResponseEntity<ApiError> handleJourneyExecutionNotFound(JourneyExecutionNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(InvalidJourneyDefinitionException.class)
    public ResponseEntity<ApiError> handleInvalidJourneyDefinition(InvalidJourneyDefinitionException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(InvalidLeadIntakeAgentAssignmentException.class)
    public ResponseEntity<ApiError> handleInvalidLeadIntakeAgentAssignment(InvalidLeadIntakeAgentAssignmentException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** 401, not 404/403 -- deliberately reveals nothing about whether the credential exists, belongs to a disabled organization, or was simply never issued (see {@code InvalidLeadIntakeCredentialException}'s Javadoc). */
    @ExceptionHandler(InvalidLeadIntakeCredentialException.class)
    public ResponseEntity<ApiError> handleInvalidLeadIntakeCredential(InvalidLeadIntakeCredentialException ex) {
        return build(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(KnowledgeBaseNotFoundException.class)
    public ResponseEntity<ApiError> handleKnowledgeBaseNotFound(KnowledgeBaseNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(KnowledgeDocumentNotFoundException.class)
    public ResponseEntity<ApiError> handleKnowledgeDocumentNotFound(KnowledgeDocumentNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(UnsupportedDocumentTypeException.class)
    public ResponseEntity<ApiError> handleUnsupportedDocumentType(UnsupportedDocumentTypeException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(DocumentTooLargeException.class)
    public ResponseEntity<ApiError> handleDocumentTooLarge(DocumentTooLargeException ex) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, ex.getMessage());
    }

    /** Fires only if a raw upload exceeds spring.servlet.multipart.max-file-size itself (set comfortably above app.knowledge.upload.max-file-size-bytes -- see application.yaml), so {@link DocumentTooLargeException} above is what normally handles this case with a more specific message. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException ex) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, "The uploaded file is too large");
    }

    @ExceptionHandler(DuplicateDocumentException.class)
    public ResponseEntity<ApiError> handleDuplicateDocument(DuplicateDocumentException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    /**
     * {@link DocumentProcessingException}/{@link EmbeddingProviderException} reaching here (as
     * opposed to being caught inside {@code KnowledgeDocumentService}'s own processing pipeline,
     * where they instead mark the document {@code FAILED}) means a caller invoked something
     * outside document upload/processing that hit one directly -- currently only possible from
     * {@code RetrievalService} re-throwing an embedding failure, which {@code ChatService} itself
     * already catches and degrades gracefully from (see its Javadoc), so a client should never
     * actually observe this handler firing in practice. Mapped defensively to 502, matching
     * {@code LlmProviderException}'s treatment of "an upstream AI provider call failed."
     */
    @ExceptionHandler({DocumentProcessingException.class, EmbeddingProviderException.class})
    public ResponseEntity<ApiError> handleKnowledgeProcessingFailure(RuntimeException ex) {
        return build(HttpStatus.BAD_GATEWAY, "The knowledge processing request failed");
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ApiError> handleEntityNotFound(EntityNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, "The requested resource was not found");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        return build(HttpStatus.CONFLICT, "The request conflicts with existing data");
    }

    /**
     * A malformed path/query value that can't convert to its declared type -- most commonly a
     * non-UUID string in a {@code @PathVariable UUID} segment (e.g. {@code
     * /api/public/widgets/not-a-uuid/config}). This is caller input error, not a server fault;
     * without this handler it previously fell through to the generic 500 handler below across
     * every UUID-typed path variable in the application, which both mislabels a client mistake
     * as an unexpected server error and needlessly logs it at ERROR with a full stack trace.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return build(HttpStatus.BAD_REQUEST, "Invalid value for parameter: " + ex.getName());
    }

    /**
     * A malformed request body -- most commonly an unparseable enum value (e.g. {@code
     * {"plan":"ENTERPRISE_ULTRA"}} against {@code CheckoutRequest.plan}) or invalid JSON syntax.
     * Same reasoning as {@link #handleTypeMismatch}: this is caller input error, not a server
     * fault, and without this handler it previously fell through to the generic 500 handler below
     * for every {@code @RequestBody}-bound controller in the application.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleMessageNotReadable(HttpMessageNotReadableException ex) {
        return build(HttpStatus.BAD_REQUEST, "The request body is malformed or contains an invalid value");
    }

    /** A required {@code @RequestHeader} (e.g. {@code Stripe-Signature} on the webhook endpoint) was missing -- caller input error, same reasoning as {@link #handleTypeMismatch}. */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiError> handleMissingRequestHeader(MissingRequestHeaderException ex) {
        return build(HttpStatus.BAD_REQUEST, "Missing required header: " + ex.getHeaderName());
    }

    /**
     * Thrown when a {@code @Version}-checked entity (e.g. {@code OrganizationLlmQuota}) was
     * modified by another request between this request's read and write -- a sibling failure
     * mode to {@link DataIntegrityViolationException}, not a subtype of it, so it needs its own
     * handler rather than falling through to the generic 500 below.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleOptimisticLockingFailure(OptimisticLockingFailureException ex) {
        return build(HttpStatus.CONFLICT, "This was updated by someone else in the meantime. Please retry.");
    }

    @ExceptionHandler(TraceNotFoundException.class)
    public ResponseEntity<ApiError> handleTraceNotFound(TraceNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(TraceReplayNotAvailableException.class)
    public ResponseEntity<ApiError> handleTraceReplayNotAvailable(TraceReplayNotAvailableException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(EvaluationDatasetNotFoundException.class)
    public ResponseEntity<ApiError> handleEvaluationDatasetNotFound(EvaluationDatasetNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(EvaluationRunNotFoundException.class)
    public ResponseEntity<ApiError> handleEvaluationRunNotFound(EvaluationRunNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(EvaluationResultNotFoundException.class)
    public ResponseEntity<ApiError> handleEvaluationResultNotFound(EvaluationResultNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(EvaluationCaseNotFoundException.class)
    public ResponseEntity<ApiError> handleEvaluationCaseNotFound(EvaluationCaseNotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return build(HttpStatus.BAD_REQUEST, message.isBlank() ? "Validation failed" : message);
    }

    /**
     * The only handler that logs at ERROR with a full stack trace -- every other handler above
     * maps a known, expected domain condition to its status, and does not warrant one. Deliberately
     * logs method/URI/requestId/userId/organizationId (never the request body, headers, or any
     * exception detail that could contain secrets) so an on-call engineer can find the failing
     * request in logs from the {@code X-Request-Id} a caller reports, without needing the client
     * to have captured anything beyond that one header.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error(
                "Unhandled exception method={} uri={} requestId={} userId={} organizationId={}",
                request.getMethod(),
                request.getRequestURI(),
                MDC.get(CorrelationIdFilter.MDC_KEY),
                resolveAuthenticatedUserId(),
                resolveOrganizationId(request),
                ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");
    }

    private String resolveAuthenticatedUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser principal) {
            return principal.getId().toString();
        }
        return "anonymous";
    }

    /**
     * Every organization-scoped endpoint carries {@code organizationId} as a path variable (see
     * {@code AgentController}, {@code OrganizationController}); reading it back from Spring MVC's
     * own resolved path-variable map is always safe (never a raw, unvalidated request value) and
     * requires no per-controller wiring.
     */
    @SuppressWarnings("unchecked")
    private String resolveOrganizationId(HttpServletRequest request) {
        Object pathVariables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (pathVariables instanceof Map<?, ?> variables) {
            Object organizationId = ((Map<String, String>) variables).get("organizationId");
            if (organizationId != null) {
                return organizationId.toString();
            }
        }
        return "n/a";
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message) {
        return build(status, message, null);
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message, String errorCode) {
        String requestId = MDC.get(CorrelationIdFilter.MDC_KEY);
        return ResponseEntity.status(status).body(new ApiError(status.value(), message, errorCode, Instant.now(), requestId));
    }
}
