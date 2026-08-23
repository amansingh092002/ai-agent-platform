package com.aiagent.platform.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.LogoutRequest;
import com.aiagent.platform.auth.dto.RefreshRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import tools.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RefreshTokenApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    private AuthTokenResponse registerAndLogin() throws Exception {
        String username = "refreshuser" + UUID.randomUUID();
        String password = "password123";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest(username, username + "@example.com", password))))
                .andExpect(status().isCreated());

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, password))))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class);
    }

    @Test
    void successfulRefreshReturnsNewRotatedTokenPair() throws Exception {
        AuthTokenResponse initial = registerAndLogin();

        MvcResult result = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshRequest(initial.refreshToken()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andReturn();

        AuthTokenResponse rotated =
                objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class);

        assertThat(rotated.refreshToken()).isNotEqualTo(initial.refreshToken());
        assertThat(rotated.accessToken()).isNotEqualTo(initial.accessToken());
    }

    @Test
    void oldRotatedTokenCannotBeReusedAfterRefresh() throws Exception {
        AuthTokenResponse initial = registerAndLogin();

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshRequest(initial.refreshToken()))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshRequest(initial.refreshToken()))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredRefreshTokenIsRejected() throws Exception {
        AuthTokenResponse initial = registerAndLogin();

        String hash = TokenHasher.sha256(initial.refreshToken());
        RefreshToken token = refreshTokenRepository.findByTokenHash(hash).orElseThrow();
        token.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        refreshTokenRepository.saveAndFlush(token);

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshRequest(initial.refreshToken()))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void revokedRefreshTokenIsRejected() throws Exception {
        AuthTokenResponse initial = registerAndLogin();

        String hash = TokenHasher.sha256(initial.refreshToken());
        RefreshToken token = refreshTokenRepository.findByTokenHash(hash).orElseThrow();
        token.setRevoked(true);
        refreshTokenRepository.saveAndFlush(token);

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshRequest(initial.refreshToken()))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheSuppliedRefreshTokenSoItCanNoLongerBeUsed() throws Exception {
        AuthTokenResponse initial = registerAndLogin();

        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + initial.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LogoutRequest(initial.refreshToken()))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshRequest(initial.refreshToken()))))
                .andExpect(status().isUnauthorized());
    }
}
