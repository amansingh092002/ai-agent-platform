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
 * End-to-end coverage of {@link CorrelationIdFilter} through the real filter chain: a
 * successful response, an error response, and an incoming header both present and absent.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CorrelationIdApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void successfulResponseCarriesAGeneratedRequestIdHeader() throws Exception {
        MvcResult result = mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andReturn();

        String requestId = result.getResponse().getHeader(CorrelationIdFilter.HEADER_NAME);
        assertThat(requestId).isNotBlank();
    }

    @Test
    void aValidClientSuppliedRequestIdIsEchoedBackUnchanged() throws Exception {
        MvcResult result = mockMvc.perform(get("/actuator/health").header(CorrelationIdFilter.HEADER_NAME, "e2e-test-id-42"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getHeader(CorrelationIdFilter.HEADER_NAME)).isEqualTo("e2e-test-id-42");
    }

    @Test
    void errorResponseCarriesTheSameRequestIdInBothTheHeaderAndTheApiErrorBody() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations").header(CorrelationIdFilter.HEADER_NAME, "error-path-id"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.requestId").value("error-path-id"))
                .andReturn();

        assertThat(result.getResponse().getHeader(CorrelationIdFilter.HEADER_NAME)).isEqualTo("error-path-id");
    }

    @Test
    void anInvalidClientSuppliedRequestIdIsReplacedRatherThanReflectedRaw() throws Exception {
        MvcResult result = mockMvc.perform(get("/actuator/health").header(CorrelationIdFilter.HEADER_NAME, "has spaces"))
                .andExpect(status().isOk())
                .andReturn();

        String requestId = result.getResponse().getHeader(CorrelationIdFilter.HEADER_NAME);
        assertThat(requestId).isNotEqualTo("has spaces");
        assertThat(requestId).doesNotContain(" ");
    }
}
