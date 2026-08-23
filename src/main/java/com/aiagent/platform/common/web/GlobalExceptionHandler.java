package com.aiagent.platform.common.web;

import com.aiagent.platform.agent.AgentArchivedException;
import com.aiagent.platform.agent.AgentNotActiveException;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.auth.DuplicateEmailException;
import com.aiagent.platform.auth.DuplicateUsernameException;
import com.aiagent.platform.auth.InvalidCredentialsException;
import com.aiagent.platform.auth.InvalidRefreshTokenException;
import com.aiagent.platform.auth.InvalidResetTokenException;
import com.aiagent.platform.conversation.ConversationNotFoundException;
import com.aiagent.platform.knowledge.DocumentProcessingException;
import com.aiagent.platform.knowledge.DocumentTooLargeException;
import com.aiagent.platform.knowledge.DuplicateDocumentException;
import com.aiagent.platform.knowledge.KnowledgeBaseNotFoundException;
import com.aiagent.platform.knowledge.KnowledgeDocumentNotFoundException;
import com.aiagent.platform.knowledge.UnsupportedDocumentTypeException;
import com.aiagent.platform.knowledge.embedding.EmbeddingProviderException;
import com.aiagent.platform.llm.LlmProviderException;
import com.aiagent.platform.llm.LlmQuotaExceededException;
import com.aiagent.platform.tool.AgentToolLoopLimitExceededException;
import com.aiagent.platform.organization.InvalidRoleAssignmentException;
import com.aiagent.platform.organization.OrganizationAccessDeniedException;
import com.aiagent.platform.organization.OrganizationConflictException;
import com.aiagent.platform.organization.OrganizationNotFoundException;
import com.aiagent.platform.widget.WidgetNotFoundException;
import com.aiagent.platform.widget.WidgetOriginNotAllowedException;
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
import org.springframework.web.bind.MethodArgumentNotValidException;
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
     * Thrown when a {@code @Version}-checked entity (e.g. {@code OrganizationLlmQuota}) was
     * modified by another request between this request's read and write -- a sibling failure
     * mode to {@link DataIntegrityViolationException}, not a subtype of it, so it needs its own
     * handler rather than falling through to the generic 500 below.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleOptimisticLockingFailure(OptimisticLockingFailureException ex) {
        return build(HttpStatus.CONFLICT, "This was updated by someone else in the meantime. Please retry.");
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
