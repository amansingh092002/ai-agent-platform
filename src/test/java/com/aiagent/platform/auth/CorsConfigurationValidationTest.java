package com.aiagent.platform.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Unit coverage of {@link SecurityConfig#corsConfigurationSource(List, long)}'s startup
 * validation -- deliberately not a {@code @SpringBootTest}: an invalid value here must fail
 * application *startup*, so exercising the bean method directly is the fastest, most precise way
 * to prove that without booting (or deliberately failing to boot) a full context per case.
 */
class CorsConfigurationValidationTest {

    private final SecurityConfig securityConfig = new SecurityConfig();

    @Test
    void rejectsAWildcardOrigin() {
        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(List.of("*"), 3600))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("*");
    }

    @Test
    void rejectsAWildcardOriginEvenAlongsideValidOnes() {
        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(List.of("https://app.example.com", "*"), 3600))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsABlankOrigin() {
        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(List.of("   "), 3600))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnOriginMissingAScheme() {
        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(List.of("example.com"), 3600))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnOriginWithAPath() {
        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(List.of("https://example.com/app"), 3600))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnOriginWithATrailingSlash() {
        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(List.of("https://example.com/"), 3600))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnOriginWithAQueryString() {
        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(List.of("https://example.com?x=1"), 3600))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnUnsupportedScheme() {
        assertThatThrownBy(() -> securityConfig.corsConfigurationSource(List.of("ftp://example.com"), 3600))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void acceptsAValidHttpsOriginWithAnExplicitPort() {
        CorsConfigurationSource source =
                securityConfig.corsConfigurationSource(List.of("https://app.example.com:8443"), 3600);

        CorsConfiguration configuration = resolveConfiguration(source);
        assertThat(configuration.getAllowedOrigins()).containsExactly("https://app.example.com:8443");
    }

    @Test
    void acceptsLocalhostWithAPortAndAppliesCredentialsAndMaxAgeDefaults() {
        CorsConfiguration configuration =
                resolveConfiguration(securityConfig.corsConfigurationSource(List.of("http://localhost:5173"), 3600));

        assertThat(configuration.getAllowCredentials()).isFalse();
        assertThat(configuration.getMaxAge()).isEqualTo(3600L);
        assertThat(configuration.getAllowedMethods()).containsExactlyInAnyOrder("GET", "POST", "PATCH", "DELETE", "OPTIONS");
        assertThat(configuration.getAllowedHeaders()).containsExactlyInAnyOrder("Authorization", "Content-Type");
    }

    @Test
    void appliesAConfiguredPreflightMaxAge() {
        CorsConfiguration configuration =
                resolveConfiguration(securityConfig.corsConfigurationSource(List.of("http://localhost:5173"), 7200));

        assertThat(configuration.getMaxAge()).isEqualTo(7200L);
    }

    private CorsConfiguration resolveConfiguration(CorsConfigurationSource source) {
        UrlBasedCorsConfigurationSource urlBasedSource = (UrlBasedCorsConfigurationSource) source;
        return urlBasedSource.getCorsConfigurations().get("/api/**");
    }
}
