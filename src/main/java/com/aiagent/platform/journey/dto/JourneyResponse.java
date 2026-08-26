package com.aiagent.platform.journey.dto;

import com.aiagent.platform.journey.CustomerJourney;
import com.aiagent.platform.journey.JourneyTriggerType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record JourneyResponse(
        UUID id,
        String name,
        String description,
        JourneyTriggerType triggerType,
        UUID defaultAgentId,
        boolean enabled,
        int maxDurationMinutes,
        long version,
        List<JourneyStepResponse> steps,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static JourneyResponse from(CustomerJourney journey, List<JourneyStepResponse> steps) {
        return new JourneyResponse(
                journey.getId(), journey.getName(), journey.getDescription(), journey.getTriggerType(), journey.getDefaultAgentId(),
                journey.isEnabled(), journey.getMaxDurationMinutes(), journey.getVersion(), steps, journey.getCreatedAt(), journey.getUpdatedAt());
    }
}
