package com.aiagent.platform.journey.dto;

import java.util.UUID;

/** Never carries the API key itself or its hash. */
public record LeadIntakeStatusResponse(boolean enabled, UUID defaultAgentId) {

    public static LeadIntakeStatusResponse notEnabled() {
        return new LeadIntakeStatusResponse(false, null);
    }
}
