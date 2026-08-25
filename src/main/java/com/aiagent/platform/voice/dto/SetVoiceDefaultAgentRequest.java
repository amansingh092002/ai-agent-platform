package com.aiagent.platform.voice.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record SetVoiceDefaultAgentRequest(@NotNull UUID agentId) {
}
