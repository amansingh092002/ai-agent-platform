package com.aiagent.platform.analytics.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record UpdateOutcomeValueConfigRequest(
        @NotBlank @Size(max = 10) String currency,
        @DecimalMin("0.0") BigDecimal estimatedValuePerLead,
        @DecimalMin("0.0") BigDecimal estimatedValuePerAppointment,
        @DecimalMin("0.0") BigDecimal estimatedValuePerConversion) {
}
