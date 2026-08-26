package com.aiagent.platform.analytics.dto;

import java.math.BigDecimal;

public record OutcomeValueConfigResponse(
        String currency,
        BigDecimal estimatedValuePerLead,
        BigDecimal estimatedValuePerAppointment,
        BigDecimal estimatedValuePerConversion) {
}
