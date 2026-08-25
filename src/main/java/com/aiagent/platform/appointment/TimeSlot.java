package com.aiagent.platform.appointment;

import java.time.Instant;

public record TimeSlot(Instant start, Instant end) {
}
