package com.aiagent.platform.appointment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record UpdateAppointmentStatusRequest(@NotNull @Pattern(regexp = "BOOKED|CANCELLED|COMPLETED") String status) {
}
