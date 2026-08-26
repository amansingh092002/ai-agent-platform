package com.aiagent.platform.journey.dto;

/** The plaintext API key -- returned exactly once, at creation/rotation time, and never retrievable again (see {@code LeadIntakeService}'s Javadoc). */
public record LeadIntakeKeyResponse(String apiKey) {
}
