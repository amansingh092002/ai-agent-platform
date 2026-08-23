package com.aiagent.platform.organization.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Deliberately excludes {@code slug} and {@code status}: those are immutable via this endpoint (slug is permanent, status changes only via the dedicated archive flow). */
public record UpdateOrganizationRequest(@NotBlank @Size(max = 150) String name) {
}
