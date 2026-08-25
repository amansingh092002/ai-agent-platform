package com.aiagent.platform.whatsapp.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Everything Meta's Embedded Signup JS SDK hands back to the authenticated dashboard page via its
 * {@code message} event callback -- {@code code} is exchanged server-side for an access token
 * (see {@code WhatsAppApiClient#exchangeCodeForToken}); {@code phoneNumberId}/{@code
 * businessAccountId} are then independently VERIFIED server-side (see {@code
 * WhatsAppOnboardingService#connect}) against that freshly-exchanged token before ever being
 * trusted or persisted -- a caller cannot simply claim any {@code phoneNumberId} it likes.
 */
public record ConnectWhatsAppRequest(
        @NotBlank String code,
        @NotBlank String phoneNumberId,
        String businessAccountId) {
}
