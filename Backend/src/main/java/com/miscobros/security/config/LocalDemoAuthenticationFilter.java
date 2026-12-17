package com.miscobros.security.config;

import com.miscobros.security.RequestIdentity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** No token issuing endpoint and no shared secret: this filter only serves a bound local demo. */
final class LocalDemoAuthenticationFilter extends OncePerRequestFilter {
    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().substring(request.getContextPath().length()).startsWith("/api/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        boolean forwarded = Collections.list(request.getHeaderNames()).stream()
            .map(name -> name.toLowerCase(Locale.ROOT))
            .anyMatch(name -> name.equals("forwarded") || name.startsWith("x-forwarded-"));
        if (!LOOPBACK.contains(request.getRemoteAddr()) || forwarded) {
            SecurityErrors.forbidden(response);
            return;
        }
        if (request.getHeader("Authorization") != null) {
            SecurityErrors.unauthorized(response);
            return;
        }
        var authentication = UsernamePasswordAuthenticationToken.authenticated(RequestIdentity.localDemo(), null,
            List.of(new SimpleGrantedAuthority("SCOPE_notifications:read"),
                new SimpleGrantedAuthority("SCOPE_notifications:write")));
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }
}
