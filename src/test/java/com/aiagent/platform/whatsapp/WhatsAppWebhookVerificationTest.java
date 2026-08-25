package com.aiagent.platform.whatsapp;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Meta's one-time subscription verification handshake -- {@code GET /api/public/whatsapp/webhook}
 * (see the phase's explicit "verify the configured verify token, return the challenge only when
 * validation succeeds, never log verification secrets, safe failure on invalid requests").
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "META_WHATSAPP_VERIFY_TOKEN=correct-verify-token")
class WhatsAppWebhookVerificationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aValidVerificationRequestReturnsTheChallengeVerbatim() throws Exception {
        mockMvc.perform(get("/api/public/whatsapp/webhook")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", "correct-verify-token")
                        .param("hub.challenge", "challenge-abc-123"))
                .andExpect(status().isOk())
                .andExpect(content().string("challenge-abc-123"));
    }

    @Test
    void anIncorrectVerifyTokenIsRejectedWithForbidden() throws Exception {
        mockMvc.perform(get("/api/public/whatsapp/webhook")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", "wrong-token")
                        .param("hub.challenge", "challenge-abc-123"))
                .andExpect(status().isForbidden());
    }

    @Test
    void aNonSubscribeModeIsRejectedEvenWithACorrectToken() throws Exception {
        mockMvc.perform(get("/api/public/whatsapp/webhook")
                        .param("hub.mode", "unsubscribe")
                        .param("hub.verify_token", "correct-verify-token")
                        .param("hub.challenge", "challenge-abc-123"))
                .andExpect(status().isForbidden());
    }

    @Test
    void missingParametersAreRejectedSafelyRatherThanThrowing() throws Exception {
        mockMvc.perform(get("/api/public/whatsapp/webhook")).andExpect(status().isForbidden());
    }
}
