package com.aiagent.platform.auth.dto;

import com.aiagent.platform.auth.PlatformRole;

/**
 * Phase R1.1: what the frontend needs, globally (not per-organization), to decide Admin UI vs.
 * Client UI at login -- {@code platformRole}, freshly read from the database on every call (see
 * {@code AuthenticatedUser#getPlatformRole}), never cached in the JWT. Replaces R1's
 * {@code ORGANIZATION_MANAGE}-based mode resolution as the UI-mode authority.
 */
public record AuthMeResponse(Long userId, String username, String email, PlatformRole platformRole) {
}
