package com.miscobros.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.miscobros.security.CurrentIdentity;
import com.miscobros.security.RequestIdentity;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiRequestLimitsFilterTests {
    private final CurrentIdentity identity = mock(CurrentIdentity.class);

    @Test
    void oversizedBodyIsRejectedEvenWithoutContentLength() throws Exception {
        var filter = new ApiRequestLimitsFilter(identity, false, 10, 5, Clock.systemUTC());
        var request = new MockHttpServletRequest("POST", "/api/v1/case-files") {
            @Override public long getContentLengthLong() { return -1; }
        };
        request.setContent(new byte[ApiRequestLimitsFilter.MAX_BODY_BYTES + 1]);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (incoming, outgoing) -> { throw new AssertionError("Body reached controller"); });
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void validBodyIsAvailableToTheControllerAfterCountingIt() throws Exception {
        var filter = new ApiRequestLimitsFilter(identity, false, 10, 5, Clock.systemUTC());
        var request = new MockHttpServletRequest("POST", "/api/v1/case-files");
        request.setContent("{\"subject\":\"Prueba UTF-8: á\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (incoming, outgoing) ->
            assertThat(new String(incoming.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo("{\"subject\":\"Prueba UTF-8: á\"}"));
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void budgetsAreScopedByOrganizationAndResetWithTime() throws Exception {
        AtomicLong millis = new AtomicLong(100000);
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return Instant.ofEpochMilli(millis.get()); }
        };
        var filter = new ApiRequestLimitsFilter(identity, true, 2, 1, clock);
        when(identity.current()).thenReturn(new RequestIdentity("organization-a", "reader", false));
        assertThat(send(filter, "GET").getStatus()).isEqualTo(200);
        assertThat(send(filter, "GET").getStatus()).isEqualTo(200);
        var limited = send(filter, "GET");
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getHeader("Retry-After")).isEqualTo("60");
        when(identity.current()).thenReturn(new RequestIdentity("organization-b", "reader", false));
        assertThat(send(filter, "GET").getStatus()).isEqualTo(200);
        millis.addAndGet(60000);
        when(identity.current()).thenReturn(new RequestIdentity("organization-a", "reader", false));
        assertThat(send(filter, "GET").getStatus()).isEqualTo(200);
    }

    @Test
    void writesHaveASeparateLowerBudget() throws Exception {
        when(identity.current()).thenReturn(new RequestIdentity("organization-a", "writer", false));
        var filter = new ApiRequestLimitsFilter(identity, true, 10, 1, Clock.systemUTC());
        assertThat(send(filter, "POST").getStatus()).isEqualTo(200);
        assertThat(send(filter, "POST").getStatus()).isEqualTo(429);
        assertThat(send(filter, "GET").getStatus()).isEqualTo(200);
    }

    private MockHttpServletResponse send(ApiRequestLimitsFilter filter, String method) throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(method, "/api/v1/case-files"), response, (request, outgoing) -> { });
        return response;
    }
}
