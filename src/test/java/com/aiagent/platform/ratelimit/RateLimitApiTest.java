package com.aiagent.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.ForgotPasswordRequest;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Default-configuration coverage: proves rate limiting (enabled with its real, generous default
 * limits) does not interfere with normal authentication functionality, and that it never touches
 * authenticated dashboard endpoints at all. Threshold-crossing ("above the limit returns 429")
 * and per-key isolation are covered separately in {@link RateLimitConfigurationApiTest}, which
 * overrides the limits down to small numbers so those scenarios don't require dozens of requests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RateLimitApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void registerAndLoginStillSucceedNormallyWithRateLimitingEnabled() throws Exception {
        String username = "ratelimitok" + UUID.randomUUID();

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest(username, username + "@example.com", "password123"))))
                .andExpect(status().isCreated());

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, "password123"))))
                .andExpect(status().isOk())
                .andReturn();

        AuthTokenResponse tokens =
                objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class);
        assertThat(tokens.accessToken()).isNotBlank();
    }

    @Test
    void forgotPasswordStillSucceedsNormallyWithRateLimitingEnabled() throws Exception {
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("nobody@example.com"))))
                .andExpect(status().isOk());
    }

    @Test
    void authenticatedDashboardEndpointsAreNeverRateLimited() throws Exception {
        String username = "ratelimitdash" + UUID.randomUUID();
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest(username, username + "@example.com", "password123"))))
                .andExpect(status().isCreated());
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, "password123"))))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken =
                objectMapper.readValue(loginResult.getResponse().getContentAsString(), AuthTokenResponse.class).accessToken();

        // Far more requests than any of the four rate-limited endpoints' default limits --
        // every single one must succeed, proving GET /api/organizations (an authenticated
        // dashboard endpoint) is entirely untouched by the rate limiter.
        for (int i = 0; i < 25; i++) {
            mockMvc.perform(get("/api/organizations").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                    .andExpect(status().isOk());
        }
    }
}
