package com.aiagent.platform.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Focused, HTTP-independent unit coverage of {@link CorrelationIdFilter}'s id generation/validation/MDC lifecycle. */
class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void generatesARequestIdWhenTheClientSuppliesNone() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        assertThat(response.getHeader(CorrelationIdFilter.HEADER_NAME)).isNotBlank();
    }

    @Test
    void preservesAValidIncomingRequestId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER_NAME, "client-supplied-id-123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        assertThat(response.getHeader(CorrelationIdFilter.HEADER_NAME)).isEqualTo("client-supplied-id-123");
    }

    @Test
    void replacesAnInvalidIncomingRequestIdInsteadOfEchoingItBack() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER_NAME, "bad id with spaces\r\nInjected: header");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        String returned = response.getHeader(CorrelationIdFilter.HEADER_NAME);
        assertThat(returned).isNotEqualTo("bad id with spaces\r\nInjected: header");
        assertThat(returned).doesNotContain(" ", "\r", "\n");
    }

    @Test
    void rejectsAnOverlyLongIncomingRequestId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER_NAME, "a".repeat(500));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        assertThat(response.getHeader(CorrelationIdFilter.HEADER_NAME)).hasSizeLessThan(500);
    }

    @Test
    void putsTheRequestIdInMdcWhileTheChainRuns() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER_NAME, "mdc-check-id");
        MockHttpServletResponse response = new MockHttpServletResponse();

        String[] seenDuringChain = new String[1];
        filter.doFilter(request, response, (req, res) -> seenDuringChain[0] = MDC.get(CorrelationIdFilter.MDC_KEY));

        assertThat(seenDuringChain[0]).isEqualTo("mdc-check-id");
    }

    @Test
    void clearsMdcAfterTheChainCompletesSuccessfully() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {});

        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void clearsMdcEvenWhenTheChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain throwingChain = (req, res) -> {
            throw new IllegalStateException("downstream failure");
        };

        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class, () -> filter.doFilter(request, response, throwingChain));

        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }
}
