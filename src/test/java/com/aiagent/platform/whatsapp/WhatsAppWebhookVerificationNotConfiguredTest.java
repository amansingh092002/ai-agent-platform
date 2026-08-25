package com.aiagent.platform.whatsapp;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** A separate class (not {@code @TestPropertySource}-overridden) so it genuinely exercises the real, unset default -- confirms verification fails closed, safely, when {@code META_WHATSAPP_VERIFY_TOKEN} was never configured, exactly as local development (no WhatsApp credentials) requires. */
@SpringBootTest
@AutoConfigureMockMvc
class WhatsAppWebhookVerificationNotConfiguredTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void verificationFailsSafelyWhenNoVerifyTokenIsConfiguredAtAll() throws Exception {
        mockMvc.perform(get("/api/public/whatsapp/webhook")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", "anything-at-all")
                        .param("hub.challenge", "challenge-abc-123"))
                .andExpect(status().isForbidden());
    }
}
