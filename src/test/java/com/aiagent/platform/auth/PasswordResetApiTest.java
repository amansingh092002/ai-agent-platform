package com.aiagent.platform.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.ForgotPasswordRequest;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RefreshRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.auth.dto.ResetPasswordRequest;
import tools.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PasswordResetApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @MockitoBean
    private PasswordResetEmailSender passwordResetEmailSender;

    private String registerAndReturnEmail(String username, String password) throws Exception {
        String email = username + "@example.com";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(username, email, password))))
                .andExpect(status().isCreated());
        return email;
    }

    /** Triggers forgot-password and captures the raw token passed to the (mocked) email sender -- the only place it ever appears. */
    private String triggerForgotPasswordAndCaptureRawToken(String email) throws Exception {
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(email))))
                .andExpect(status().isOk());

        ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(passwordResetEmailSender).sendPasswordResetEmail(any(User.class), tokenCaptor.capture());
        return tokenCaptor.getValue();
    }

    @Test
    void unknownEmailStillReturnsGenericSuccessResponse() throws Exception {
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ForgotPasswordRequest("no-such-" + UUID.randomUUID() + "@example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void validResetTokenChangesPasswordAndRevokesRefreshTokens() throws Exception {
        String username = "resetuser" + UUID.randomUUID();
        String email = registerAndReturnEmail(username, "originalPassword1");

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, "originalPassword1"))))
                .andExpect(status().isOk())
                .andReturn();
        AuthTokenResponse tokens =
                objectMapper.readValue(loginResult.getResponse().getContentAsString(), AuthTokenResponse.class);

        String rawResetToken = triggerForgotPasswordAndCaptureRawToken(email);

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(rawResetToken, "brandNewPassword1"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, "originalPassword1"))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, "brandNewPassword1"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshRequest(tokens.refreshToken()))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredResetTokenIsRejected() throws Exception {
        String username = "resetuser" + UUID.randomUUID();
        String email = registerAndReturnEmail(username, "originalPassword1");
        String rawResetToken = triggerForgotPasswordAndCaptureRawToken(email);

        String hash = TokenHasher.sha256(rawResetToken);
        PasswordResetToken token = passwordResetTokenRepository.findByTokenHash(hash).orElseThrow();
        token.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        passwordResetTokenRepository.saveAndFlush(token);

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(rawResetToken, "brandNewPassword1"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void alreadyUsedResetTokenIsRejected() throws Exception {
        String username = "resetuser" + UUID.randomUUID();
        String email = registerAndReturnEmail(username, "originalPassword1");
        String rawResetToken = triggerForgotPasswordAndCaptureRawToken(email);

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(rawResetToken, "brandNewPassword1"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(rawResetToken, "yetAnotherPassword1"))))
                .andExpect(status().isBadRequest());
    }
}
