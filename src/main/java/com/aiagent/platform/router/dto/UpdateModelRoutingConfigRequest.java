package com.aiagent.platform.router.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record UpdateModelRoutingConfigRequest(
        @NotNull @Pattern(regexp = "FIXED|AUTO") String modelRoutingMode,
        @Pattern(regexp = "FAST|BALANCED|PREMIUM") String preferredModelTier,
        @Pattern(regexp = "FAST|BALANCED|PREMIUM") String maxModelTier) {
}
