package com.aiagent.platform.instagram.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record SetInstagramDefaultAgentRequest(@NotNull UUID agentId) {
}
