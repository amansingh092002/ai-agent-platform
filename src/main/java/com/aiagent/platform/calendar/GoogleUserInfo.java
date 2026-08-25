package com.aiagent.platform.calendar;

/** The minimal identity of the connected Google account -- only what is needed to show a safe "connected as ___" label. */
public record GoogleUserInfo(String email) {
}
