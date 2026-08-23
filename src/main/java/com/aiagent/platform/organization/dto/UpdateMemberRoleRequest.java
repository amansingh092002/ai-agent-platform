package com.aiagent.platform.organization.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record UpdateMemberRoleRequest(@NotNull UUID roleId) {
}
