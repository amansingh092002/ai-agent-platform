package com.aiagent.platform.journey.dto;

import com.aiagent.platform.journey.JourneyTriggerType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record CreateJourneyRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 1000) String description,
        @NotNull JourneyTriggerType triggerType,
        @NotNull UUID defaultAgentId,
        Integer maxDurationMinutes,
        @NotEmpty @Valid List<JourneyStepInput> steps) {
}
