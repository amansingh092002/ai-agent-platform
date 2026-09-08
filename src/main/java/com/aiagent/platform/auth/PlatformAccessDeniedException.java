package com.aiagent.platform.auth;

/** Thrown when the caller is authenticated but does not hold platform-level {@link PlatformRole#ADMIN}. */
public class PlatformAccessDeniedException extends RuntimeException {

    public PlatformAccessDeniedException() {
        super("This action requires platform administrator access");
    }
}
