package com.aiagent.platform.calendar.dto;

import jakarta.validation.constraints.NotBlank;

public record SelectCalendarRequest(@NotBlank String calendarId) {
}
