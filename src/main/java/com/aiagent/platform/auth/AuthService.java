package com.aiagent.platform.auth;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.ForgotPasswordRequest;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.LogoutRequest;
import com.aiagent.platform.auth.dto.MessageResponse;
import com.aiagent.platform.auth.dto.RefreshRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.auth.dto.RegisterResponse;
import com.aiagent.platform.auth.dto.ResetPasswordRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Top-level orchestration for the auth API surface: register, login, refresh, logout, and password reset. */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final PasswordResetService passwordResetService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            PasswordResetService passwordResetService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.passwordResetService = passwordResetService;
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            throw new DuplicateUsernameException();
        }
        if (userRepository.existsByEmail(request.email())) {
            throw new DuplicateEmailException();
        }

        User user = new User();
        user.setUsername(request.username());
        user.setEmail(request.email());
        user.setPasswordHash(passwordEncoder.encode(request.password()));

        User saved = userRepository.save(user);
        return new RegisterResponse(saved.getId(), saved.getUsername(), saved.getEmail());
    }

    @Transactional
    public AuthTokenResponse login(LoginRequest request) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.usernameOrEmail(), request.password()));
        } catch (AuthenticationException ex) {
            throw new InvalidCredentialsException();
        }

        AuthenticatedUser principal = (AuthenticatedUser) authentication.getPrincipal();
        return issueTokenPair(principal.getId());
    }

    @Transactional
    public AuthTokenResponse refresh(RefreshRequest request) {
        var userId = refreshTokenService.validateAndRevoke(request.refreshToken());
        return issueTokenPair(userId);
    }

    @Transactional
    public MessageResponse logout(LogoutRequest request) {
        refreshTokenService.revoke(request.refreshToken());
        return new MessageResponse("Logged out successfully");
    }

    @Transactional
    public MessageResponse forgotPassword(ForgotPasswordRequest request) {
        passwordResetService.initiate(request.email());
        return new MessageResponse("If an account with that email exists, a password reset link has been sent");
    }

    @Transactional
    public MessageResponse resetPassword(ResetPasswordRequest request) {
        passwordResetService.resetPassword(request.resetToken(), request.newPassword());
        return new MessageResponse("Password has been reset successfully");
    }

    private AuthTokenResponse issueTokenPair(java.util.UUID userId) {
        String accessToken = jwtService.generateAccessToken(userId);
        String refreshToken = refreshTokenService.issue(userId);
        return new AuthTokenResponse(accessToken, refreshToken, "Bearer", jwtService.getAccessTokenExpirySeconds());
    }
}
