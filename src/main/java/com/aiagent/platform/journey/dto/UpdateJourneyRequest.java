package com.aiagent.platform.journey.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record UpdateJourneyRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 1000) String description,
        Integer maxDurationMinutes,
        @NotNull Boolean enabled,
        @NotEmpty @Valid List<JourneyStepInput> steps) {
}
