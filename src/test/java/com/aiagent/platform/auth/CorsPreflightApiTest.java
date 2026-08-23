package com.aiagent.platform.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

/**
 * End-to-end CORS preflight behavior against the real, application-local.yaml-configured
 * allowed origin ({@code http://localhost:5173}) -- complements {@link
 * CorsConfigurationValidationTest}'s unit-level validation of the bean method itself.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CorsPreflightApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void preflightForTheConfiguredOriginIsAllowedWithExpectedHeaders() throws Exception {
        mockMvc.perform(options("/api/organizations")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andExpect(header().exists(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_MAX_AGE, "3600"));
    }

    @Test
    void preflightForAnUnconfiguredOriginIsRejected() throws Exception {
        mockMvc.perform(options("/api/organizations")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void actualCrossOriginRequestFromAnUnconfiguredOriginCarriesNoAllowOriginHeader() throws Exception {
        // Not a preflight -- a simple GET with an Origin header the browser would still block
        // client-side without the Access-Control-Allow-Origin header being present.
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/actuator/health")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.com"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
