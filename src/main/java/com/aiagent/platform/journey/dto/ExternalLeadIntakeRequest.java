package com.aiagent.platform.journey.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The normalized shape section 18 asks for -- {@code source}/{@code externalId}/{@code metadata} are display-only, never used to determine organization/agent/channel ownership (see {@code LeadIntakeService}'s Javadoc). {@code metadata} is deliberately not modeled as free-form JSON in V1 -- see the phase report's limitations. */
public record ExternalLeadIntakeRequest(
        @Size(max = 100) String source,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 50) String phone,
        @Size(max = 255) String email,
        @Size(max = 200) String externalId) {
}
