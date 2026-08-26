package com.aiagent.platform.journey;

public class JourneyNotFoundException extends RuntimeException {

    public JourneyNotFoundException() {
        super("Journey not found");
    }
}
