package com.aiagent.platform.journey;

public class JourneyExecutionNotFoundException extends RuntimeException {

    public JourneyExecutionNotFoundException() {
        super("Journey execution not found");
    }
}
