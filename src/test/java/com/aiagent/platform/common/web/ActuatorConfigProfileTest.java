package com.aiagent.platform.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Static config coverage (no Spring context) proving {@code management.endpoint.health.show-details}
 * is genuinely profile-aware: locked down by default, loosened only for local developer
 * convenience, and never re-loosened by the prod profile.
 */
class ActuatorConfigProfileTest {

    @Test
    void baseConfigDefaultsHealthShowDetailsToNever() throws Exception {
        assertThat(loadProperty("application", "application.yaml", "management.endpoint.health.show-details"))
                .isEqualTo("never");
    }

    @Test
    void localProfileLoosensShowDetailsToAlwaysForDeveloperConvenience() throws Exception {
        assertThat(loadProperty(
                        "application-local", "application-local.yaml", "management.endpoint.health.show-details"))
                .isEqualTo("always");
    }

    @Test
    void prodProfileDoesNotReintroduceTheAlwaysOverride() throws Exception {
        assertThat(loadProperty("application-prod", "application-prod.yaml", "management.endpoint.health.show-details"))
                .isNotEqualTo("always");
    }

    @Test
    void redisHealthIndicatorIsDisabledSinceRedisIsNeverActuallyUsed() throws Exception {
        assertThat(loadProperty("application", "application.yaml", "management.health.redis.enabled"))
                .isEqualTo(false);
    }

    private Object loadProperty(String name, String resource, String property) throws Exception {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load(name, new ClassPathResource(resource));
        for (PropertySource<?> source : sources) {
            Object value = source.getProperty(property);
            if (value != null) {
                return value;
            }
        }
        return null;
    }
}
