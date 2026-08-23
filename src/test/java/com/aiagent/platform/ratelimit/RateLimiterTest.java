package com.aiagent.platform.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/** Focused, HTTP-independent coverage of the core atomic-counter algorithm. */
@SpringBootTest
@Transactional
class RateLimiterTest {

    @Autowired
    private RateLimiter rateLimiter;

    private String freshKey() {
        return "test:" + UUID.randomUUID();
    }

    @Test
    void allowsRequestsUpToTheLimit() {
        String key = freshKey();
        for (int i = 0; i < 3; i++) {
            assertThat(rateLimiter.tryAcquire(key, 3, Duration.ofSeconds(60))).isTrue();
        }
    }

    @Test
    void rejectsTheRequestThatExceedsTheLimit() {
        String key = freshKey();
        assertThat(rateLimiter.tryAcquire(key, 2, Duration.ofSeconds(60))).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 2, Duration.ofSeconds(60))).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 2, Duration.ofSeconds(60))).isFalse();
    }

    @Test
    void continuesRejectingEveryFurtherCallWithinTheSameWindow() {
        String key = freshKey();
        assertThat(rateLimiter.tryAcquire(key, 1, Duration.ofSeconds(60))).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 1, Duration.ofSeconds(60))).isFalse();
        assertThat(rateLimiter.tryAcquire(key, 1, Duration.ofSeconds(60))).isFalse();
    }

    @Test
    void differentKeysAreCountedIndependently() {
        String keyA = freshKey();
        String keyB = freshKey();

        assertThat(rateLimiter.tryAcquire(keyA, 1, Duration.ofSeconds(60))).isTrue();
        assertThat(rateLimiter.tryAcquire(keyA, 1, Duration.ofSeconds(60))).isFalse();
        // keyB has never been used -- its own limit is untouched by keyA's usage.
        assertThat(rateLimiter.tryAcquire(keyB, 1, Duration.ofSeconds(60))).isTrue();
    }

    @Test
    void resetsAndAllowsAgainOnceTheWindowExpires() throws InterruptedException {
        String key = freshKey();
        Duration shortWindow = Duration.ofMillis(300);

        assertThat(rateLimiter.tryAcquire(key, 1, shortWindow)).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 1, shortWindow)).isFalse();

        Thread.sleep(400);

        assertThat(rateLimiter.tryAcquire(key, 1, shortWindow)).isTrue();
    }
}
