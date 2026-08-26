package com.aiagent.platform.lead.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record UpdateLeadStatusRequest(@NotNull @Pattern(regexp = "NEW|CONTACTED|QUALIFIED|CONVERTED|LOST") String status) {
}
