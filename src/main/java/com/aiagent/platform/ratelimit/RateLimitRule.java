package com.aiagent.platform.ratelimit;

import java.time.Duration;

/** One matched rate-limit rule for the current request -- see {@link RateLimitFilter#resolveRule}. */
record RateLimitRule(String name, int limit, Duration window, boolean keyIncludesAgentId) {
}
