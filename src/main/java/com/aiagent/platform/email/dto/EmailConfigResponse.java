package com.aiagent.platform.email.dto;

/** SMTP is server-wide, environment-configured (see the README's Email section) -- there is no per-organization email connection to manage, unlike CRM/Calendar, so this is a read-only status, never a credential. */
public record EmailConfigResponse(boolean configured) {
}
