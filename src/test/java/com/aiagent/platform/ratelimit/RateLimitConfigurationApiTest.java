package com.aiagent.platform.ratelimit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.dto.ForgotPasswordRequest;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Isolated from {@link RateLimitApiTest} specifically to override every endpoint's limit down to
 * a small, easy-to-exceed number (matching this project's established {@code
 * ChatHistoryLimitApiTest}-style pattern for testing a configurable numeric limit) -- proves
 * threshold-crossing, per-key isolation, and that the configuration binding itself actually
 * takes effect, without needing dozens of requests against the real, generous defaults.
 */
@SpringBootTest(properties = {
        "app.rate-limit.login.max-requests=3",
        "app.rate-limit.login.window-seconds=60",
        "app.rate-limit.register.max-requests=3",
        "app.rate-limit.register.window-seconds=60",
        "app.rate-limit.forgot-password.max-requests=3",
        "app.rate-limit.forgot-password.window-seconds=60",
        "app.rate-limit.public-chat.max-requests=3",
        "app.rate-limit.public-chat.window-seconds=60",
})
@AutoConfigureMockMvc
@Transactional
class RateLimitConfigurationApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static final AtomicInteger IP_COUNTER = new AtomicInteger(1);

    /** A fresh, never-reused synthetic client IP per call, so each test's counters start from zero regardless of what else has run. */
    private String uniqueIp() {
        return "203.0.113." + (IP_COUNTER.getAndIncrement() % 254 + 1);
    }

    private void forgotPassword(String ip) throws Exception {
        mockMvc.perform(post("/api/auth/forgot-password")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("nobody@example.com"))))
                .andExpect(status().isOk());
    }

    @Test
    void requestsWithinTheConfiguredLimitSucceedAndTheNextOneIsRejectedWithTheApiErrorShape() throws Exception {
        String ip = uniqueIp();

        for (int i = 0; i < 3; i++) {
            forgotPassword(ip);
        }

        mockMvc.perform(post("/api/auth/forgot-password")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("nobody@example.com"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void separateClientIpsAreIsolatedFromEachOther() throws Exception {
        String ipA = uniqueIp();
        String ipB = uniqueIp();

        for (int i = 0; i < 3; i++) {
            forgotPassword(ipA);
        }
        // ipA is now exhausted...
        mockMvc.perform(post("/api/auth/forgot-password")
                        .header("X-Forwarded-For", ipA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("nobody@example.com"))))
                .andExpect(status().isTooManyRequests());

        // ...but ipB, a completely different client, is untouched.
        mockMvc.perform(post("/api/auth/forgot-password")
                        .header("X-Forwarded-For", ipB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("nobody@example.com"))))
                .andExpect(status().isOk());
    }

    @Test
    void loginLimitOverrideIsRespected() throws Exception {
        String ip = uniqueIp();
        LoginRequest badLogin = new LoginRequest("nonexistent-user", "wrong-password");

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .header("X-Forwarded-For", ip)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(badLogin)))
                    .andExpect(status().isUnauthorized()); // wrong credentials, but NOT rate-limited yet
        }

        mockMvc.perform(post("/api/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badLogin)))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void registerLimitOverrideIsRespected() throws Exception {
        String ip = uniqueIp();

        for (int i = 0; i < 3; i++) {
            String username = "ratelimitcfg" + UUID.randomUUID();
            mockMvc.perform(post("/api/auth/register")
                            .header("X-Forwarded-For", ip)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(username, username + "@example.com", "password123"))))
                    .andExpect(status().isCreated());
        }

        String username = "ratelimitcfg" + UUID.randomUUID();
        mockMvc.perform(post("/api/auth/register")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest(username, username + "@example.com", "password123"))))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void publicChatIsRateLimitedIndependentlyPerAgentEvenFromTheSameIp() throws Exception {
        String ip = uniqueIp();
        UUID agentA = UUID.randomUUID();
        UUID agentB = UUID.randomUUID();

        for (int i = 0; i < 3; i++) {
            // Neither agent exists, so a request that gets past the rate limiter reaches the
            // controller and fails with 404 (AgentNotFoundException) -- proof it wasn't rejected
            // by the rate limiter.
            mockMvc.perform(post("/api/public/agents/" + agentA + "/chat")
                            .header("X-Forwarded-For", ip)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                    .andExpect(status().isNotFound());
        }

        mockMvc.perform(post("/api/public/agents/" + agentA + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                .andExpect(status().isTooManyRequests());

        // Same IP, but a DIFFERENT agent -- its own independent counter, still fresh.
        mockMvc.perform(post("/api/public/agents/" + agentB + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                .andExpect(status().isNotFound());
    }

    /**
     * Embeddable Widget Phase: {@code /api/public/widgets/{publicId}/chat} reuses the exact same
     * {@code app.rate-limit.public-chat.*} limit as the direct agent-chat endpoint above (see
     * {@code RateLimitFilter}'s "widget-chat" rule), so this test needs no separate property
     * override -- the class-level ones already apply. Same "nonexistent id reaches the
     * controller and 404s" proof technique as the test above.
     */
    @Test
    void widgetChatIsRateLimitedIndependentlyPerWidgetEvenFromTheSameIp() throws Exception {
        String ip = uniqueIp();
        UUID widgetA = UUID.randomUUID();
        UUID widgetB = UUID.randomUUID();

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/public/widgets/" + widgetA + "/chat")
                            .header("X-Forwarded-For", ip)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                    .andExpect(status().isNotFound());
        }

        mockMvc.perform(post("/api/public/widgets/" + widgetA + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                .andExpect(status().isTooManyRequests());

        // Same IP, but a DIFFERENT widget -- its own independent counter, still fresh.
        mockMvc.perform(post("/api/public/widgets/" + widgetB + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void widgetChatCountersAreIndependentFromTheDirectAgentChatEndpointsCounters() throws Exception {
        String ip = uniqueIp();
        UUID id = UUID.randomUUID();

        // Exhaust the direct agent-chat endpoint's counter for this id/IP...
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/public/agents/" + id + "/chat")
                            .header("X-Forwarded-For", ip)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                    .andExpect(status().isNotFound());
        }
        mockMvc.perform(post("/api/public/agents/" + id + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                .andExpect(status().isTooManyRequests());

        // ...the widget-chat endpoint, using the same id and IP, is entirely unaffected.
        mockMvc.perform(post("/api/public/widgets/" + id + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "hello"))))
                .andExpect(status().isNotFound());
    }
}
