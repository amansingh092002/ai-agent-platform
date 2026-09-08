package com.aiagent.platform.admin;

/** Thrown for an unknown, expired, already-consumed, or canceled invitation token -- deliberately one generic message for all four, mirroring {@code InvalidResetTokenException}'s same reasoning: never letting a caller distinguish "wrong token" from "expired token" from "already used" (which would leak whether a given token/email combination ever existed). */
public class InvalidInvitationTokenException extends RuntimeException {

    public InvalidInvitationTokenException() {
        super("This invitation link is invalid or has expired");
    }
}
