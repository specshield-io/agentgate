package com.specshield.agentgate.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.web.ProblemResponses;
import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

class RequestSizeLimitFilterTest {

    final RequestSizeLimitFilter filter =
            new RequestSizeLimitFilter(new ProblemResponses(JsonMapper.builder().build()));

    @Test
    @DisplayName("AG-S10 a declared body over 64 KB gets 413 problem+json and never reaches the application")
    void declaredTooLarge() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setContent(new byte[RequestSizeLimitFilter.MAX_BYTES + 1]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<HttpServletRequest> reached = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> reached.set((HttpServletRequest) req));
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentAsString()).contains("payload-too-large");
        assertThat(reached.get()).isNull();
    }

    @Test
    @DisplayName("AG-S10 a body of exactly 64 KB passes unchanged")
    void atTheLimit() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setContent(new byte[RequestSizeLimitFilter.MAX_BYTES]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<HttpServletRequest> reached = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> reached.set((HttpServletRequest) req));
        assertThat(reached.get()).isSameAs(request);
        assertThat(reached.get().getInputStream().readAllBytes()).hasSize(RequestSizeLimitFilter.MAX_BYTES);
    }

    @Test
    @DisplayName("AG-S10 a body without a declared length (chunked) is refused once reading passes 64 KB")
    void chunkedTooLarge() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContent(new byte[RequestSizeLimitFilter.MAX_BYTES * 4]);
        AtomicReference<HttpServletRequest> reached = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> reached.set((HttpServletRequest) req));
        assertThatThrownBy(() -> reached.get().getInputStream().readAllBytes())
                .isInstanceOf(RequestSizeLimitFilter.TooLarge.class);
        assertThatThrownBy(() -> reached.get().getReader().lines().count())
                .hasRootCauseInstanceOf(RequestSizeLimitFilter.TooLarge.class);
    }
}
