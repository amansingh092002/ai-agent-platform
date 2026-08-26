package com.aiagent.platform.appointment;

/** Thrown when an appointment doesn't exist, or exists but doesn't belong to the organization scoping the request -- indistinguishable, by design. */
public class AppointmentNotFoundException extends RuntimeException {

    public AppointmentNotFoundException() {
        super("Appointment not found");
    }
}
