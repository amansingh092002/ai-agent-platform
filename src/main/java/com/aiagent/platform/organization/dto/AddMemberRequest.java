package com.aiagent.platform.organization.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** {@code userId} is the target platform user's numeric identity (see {@code User.numericId}), not their auth UUID. */
public record AddMemberRequest(@NotNull Long userId, @NotNull UUID roleId) {
}
