package com.aiagent.platform.whatsapp.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record SetWhatsAppDefaultAgentRequest(@NotNull UUID agentId) {
}
