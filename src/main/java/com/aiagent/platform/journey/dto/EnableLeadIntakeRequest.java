package com.aiagent.platform.journey.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record EnableLeadIntakeRequest(@NotNull UUID defaultAgentId) {
}
