package com.crowdsiege.api.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** X-Request-Id -> MDC trace.id for the request, generated when missing or malformed, MDC cleared afterwards. */
class RequestIdFilterTest {

    private static final String UUID_SHAPE = "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$";

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void validHeaderIsUsedAndClearedAfterTheRequest() throws Exception {
        assertThat(traceIdSeenBy("0HN8Q2K7_req-42")).isEqualTo("0HN8Q2K7_req-42");
        assertThat(MDC.get("trace.id")).isNull();
    }

    @Test
    void missingOrMalformedHeaderGetsAGeneratedId() throws Exception {
        String tooLong = "a".repeat(65);
        for (String bad : new String[] { null, "", "short", "has space 12345", "abc\n{\"x\":1}", "<script>alert(1)</script>", tooLong }) {
            String seen = traceIdSeenBy(bad);
            assertThat(seen).as(String.valueOf(bad)).matches(UUID_SHAPE).isNotEqualTo(bad);
            assertThat(MDC.get("trace.id")).isNull();
        }
        assertThat(traceIdSeenBy("a".repeat(64))).isEqualTo("a".repeat(64));
        assertThat(traceIdSeenBy("12345678")).isEqualTo("12345678");
    }

    @Test
    void mdcIsClearedWhenTheChainThrows() {
        RequestIdFilter filter = new RequestIdFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/csg/v1/leaderboard");
        request.addHeader("X-Request-Id", "abcdefgh1234");
        try {
            filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
                throw new IllegalStateException("boom");
            });
        } catch (Exception expected) {
            // the filter must not swallow it
            assertThat(expected).isInstanceOf(IllegalStateException.class);
        }
        assertThat(MDC.get("trace.id")).isNull();
    }

    @Test
    void runsBeforeEveryOtherFilter() {
        assertThat(RequestIdFilter.class.getAnnotation(Order.class).value()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
    }

    private static String traceIdSeenBy(String header) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/csg/v1/leaderboard");
        if (header != null) {
            request.addHeader("X-Request-Id", header);
        }
        AtomicReference<String> seen = new AtomicReference<>();
        new RequestIdFilter().doFilter(request, new MockHttpServletResponse(), (req, res) -> seen.set(MDC.get("trace.id")));
        return seen.get();
    }
}
