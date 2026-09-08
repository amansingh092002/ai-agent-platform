package com.aiagent.platform.admin.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * What an ADMIN provides to onboard a new business. Deliberately carries no role/platformRole
 * field of any kind -- {@code ClientOnboardingService#createClient} always creates a CLIENT,
 * never accepts one from this request (see the phase's own "Create Client should ALWAYS create
 * CLIENT" requirement).
 */
public record CreateClientRequest(
        @NotBlank @Size(max = 150) String businessName,
        @NotBlank @Email @Size(max = 255) String email) {
}
