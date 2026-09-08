package com.aiagent.platform.auth;

import com.aiagent.platform.admin.ClientOnboardingService;
import com.aiagent.platform.admin.dto.AcceptInvitationRequest;
import com.aiagent.platform.auth.dto.AuthMeResponse;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.ForgotPasswordRequest;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.LogoutRequest;
import com.aiagent.platform.auth.dto.MessageResponse;
import com.aiagent.platform.auth.dto.RefreshRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.auth.dto.RegisterResponse;
import com.aiagent.platform.auth.dto.ResetPasswordRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final ClientOnboardingService clientOnboardingService;

    public AuthController(AuthService authService, ClientOnboardingService clientOnboardingService) {
        this.authService = authService;
        this.clientOnboardingService = clientOnboardingService;
    }

    /** Phase R1.1: what the frontend needs, globally, to route to Admin UI vs. Client UI. */
    @GetMapping("/me")
    public ResponseEntity<AuthMeResponse> me(@AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(new AuthMeResponse(
                principal.getNumericId(), principal.getUsername(), principal.getUser().getEmail(), principal.getPlatformRole()));
    }

    /** Public: the invitation token itself is the authorization (see SecurityConfig). Always activates a CLIENT account. */
    @PostMapping("/invitations/accept")
    public ResponseEntity<MessageResponse> acceptInvitation(@Valid @RequestBody AcceptInvitationRequest request) {
        clientOnboardingService.acceptInvitation(request.token(), request.password());
        return ResponseEntity.ok(new MessageResponse("Account activated. You can now log in."));
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthTokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthTokenResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        return ResponseEntity.ok(authService.refresh(request));
    }

    @PostMapping("/logout")
    public ResponseEntity<MessageResponse> logout(@Valid @RequestBody LogoutRequest request) {
        return ResponseEntity.ok(authService.logout(request));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<MessageResponse> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        return ResponseEntity.ok(authService.forgotPassword(request));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<MessageResponse> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        return ResponseEntity.ok(authService.resetPassword(request));
    }
}
