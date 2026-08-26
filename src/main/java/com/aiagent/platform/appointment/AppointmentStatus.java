package com.aiagent.platform.appointment;

public enum AppointmentStatus {
    BOOKED,
    CANCELLED,
    /** Reachable only via {@code AppointmentService#updateStatus} -- a staff member confirming the appointment actually happened (Phase O). Never set automatically; there is no scheduled job that infers completion from {@code endTime} passing. */
    COMPLETED
}
