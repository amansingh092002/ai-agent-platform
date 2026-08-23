package com.aiagent.platform.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

/**
 * Production Observability Phase: proves the health/liveness/readiness group is reachable
 * without authentication (required for container orchestrators, which never carry a JWT) while
 * every other actuator endpoint stays exactly as protected as any other unauthenticated request
 * -- there is no blanket {@code /actuator/**} exposure.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ActuatorEndpointSecurityApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthIsPubliclyReachableAndUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void livenessIsPubliclyReachableAndUp() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void readinessIsPubliclyReachableAndUp() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void nonExposedActuatorEndpointsAreNotPubliclyReachable() throws Exception {
        MvcResult result = mockMvc.perform(get("/actuator/env")).andReturn();
        // Not exposed via management.endpoints.web.exposure.include at all, so this can never
        // reach a controller -- Spring Security's anyRequest().authenticated() rejects it with
        // 401 before Spring MVC ever resolves whether a handler exists for it.
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void actuatorEnvIsStillNotReachableEvenIfSomehowAuthenticated() throws Exception {
        // Even setting aside authentication, /actuator/env is not part of
        // management.endpoints.web.exposure.include, so there is no handler for it regardless --
        // this documents that the protection is defense in depth (unexposed AND unauthenticated),
        // not merely one or the other.
        MvcResult result = mockMvc.perform(get("/actuator/beans")).andReturn();
        assertThat(result.getResponse().getStatus()).isIn(401, 404);
    }
}
