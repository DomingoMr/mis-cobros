package com.miscobros.security.config;

import com.miscobros.security.CurrentIdentity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Local request budgets; placed after Spring Security so rejected credentials consume no tenant quota. */
@Component
@Order(-90)
public class ApiRequestLimitsFilter extends OncePerRequestFilter {
    static final int MAX_BODY_BYTES = 128 * 1024;
    private final CurrentIdentity identity;
    private final boolean enabled;
    private final int requestLimit;
    private final int writeLimit;
    private final Clock clock;
    private final Map<String, Budget> budgets = new HashMap<>();

    @Autowired
    public ApiRequestLimitsFilter(CurrentIdentity identity,
        @Value("${miscobros.security.rate-limit-enabled:true}") boolean enabled,
        @Value("${miscobros.security.requests-per-minute:240}") int requestLimit,
        @Value("${miscobros.security.writes-per-minute:60}") int writeLimit) {
        this(identity, enabled, requestLimit, writeLimit, Clock.systemUTC());
    }

    ApiRequestLimitsFilter(CurrentIdentity identity, boolean enabled, int requestLimit, int writeLimit, Clock clock) {
        if (requestLimit < 1 || writeLimit < 1) throw new IllegalArgumentException("Request limits must be positive");
        this.identity = identity;
        this.enabled = enabled;
        this.requestLimit = requestLimit;
        this.writeLimit = writeLimit;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(request.getContextPath() + "/api/")
            || request.getMethod().equals("OPTIONS");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        if (enabled && !allow(identity.current().organizationId(), request.getMethod().equals("POST"))) {
            response.setHeader("Retry-After", "60");
            problem(response, 429, "Request limit exceeded");
            return;
        }
        if (!request.getMethod().equals("POST")) {
            chain.doFilter(request, response);
            return;
        }
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            problem(response, 413, "Request body is too large");
            return;
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            problem(response, 413, "Request body is too large");
            return;
        }
        chain.doFilter(new BufferedRequest(request, body), response);
    }

    private synchronized boolean allow(String organizationId, boolean write) {
        long minute = clock.millis() / 60000;
        Budget budget = budgets.get(organizationId);
        if (budget == null || budget.minute != minute) {
            budgets.entrySet().removeIf(entry -> entry.getValue().minute != minute);
            // Bound memory even if a trusted issuer creates many organization identities.
            if (budgets.size() >= 1024 && !budgets.containsKey(organizationId)) return false;
            budget = new Budget(minute);
            budgets.put(organizationId, budget);
        }
        if (budget.requests >= requestLimit || (write && budget.writes >= writeLimit)) return false;
        budget.requests++;
        if (write) budget.writes++;
        return true;
    }

    private static void problem(HttpServletResponse response, int status, String title) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"type\":\"about:blank\",\"status\":" + status + ",\"title\":\"" + title + "\"}");
    }

    private static final class Budget {
        final long minute;
        int requests;
        int writes;
        Budget(long minute) { this.minute = minute; }
    }

    private static final class BufferedRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        BufferedRequest(HttpServletRequest request, byte[] body) { super(request); this.body = body; }
        @Override public int getContentLength() { return body.length; }
        @Override public long getContentLengthLong() { return body.length; }
        @Override public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(new ByteArrayInputStream(body), StandardCharsets.UTF_8));
        }
        @Override public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public int read(byte[] target, int offset, int length) { return input.read(target, offset, length); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("Asynchronous request body reads are not supported");
                }
            };
        }
    }
}
