package com.miscobros.security.config;

import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.security.SecurityTokenValidators;
import jakarta.servlet.DispatcherType;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]");
    private final SecurityProperties properties;

    public SecurityConfig(SecurityProperties properties, Environment environment, BlockchainProperties blockchain) {
        this.properties = properties;
        validateConfiguration(properties, environment, blockchain);
    }

    @Bean
    @Lazy
    @ConditionalOnProperty(prefix = "miscobros.security", name = "mode", havingValue = "jwt", matchIfMissing = true)
    @ConditionalOnMissingBean(JwtDecoder.class)
    public JwtDecoder jwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withIssuerLocation(properties.oidcIssuerUri()).build();
        decoder.setJwtValidator(SecurityTokenValidators.create(properties.oidcIssuerUri(), properties.audience()));
        return decoder;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectProvider<JwtDecoder> decoders) throws Exception {
        http.cors(cors -> cors.configurationSource(corsConfigurationSource()))
            // Authentication is stateless bearer-only; no browser cookies or HTTP Basic credentials are accepted.
            .csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, error) -> SecurityErrors.unauthorized(response))
                .accessDeniedHandler((request, response, error) -> SecurityErrors.forbidden(response)))
            .headers(headers -> headers
                .frameOptions(frame -> frame.deny())
                .referrerPolicy(referrer -> referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/security/context").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/**").hasAuthority("SCOPE_notifications:read")
                // Mutations return case details; write-only access must not bypass the read boundary.
                .requestMatchers(HttpMethod.POST, "/api/v1/**").access(AuthorizationManagers.allOf(
                    AuthorityAuthorizationManager.hasAuthority("SCOPE_notifications:read"),
                    AuthorityAuthorizationManager.hasAuthority("SCOPE_notifications:write")))
                .anyRequest().denyAll());

        if (properties.demoMode()) {
            // Construct here rather than expose a Filter bean: avoid separate servlet auto-registration.
            http.addFilterBefore(new LocalDemoAuthenticationFilter(), AnonymousAuthenticationFilter.class);
        } else {
            http.oauth2ResourceServer(resource -> resource
                .jwt(jwt -> jwt.decoder(decoders.getObject()).jwtAuthenticationConverter(new JwtAuthenticationConverter()))
                .authenticationEntryPoint((request, response, error) -> SecurityErrors.unauthorized(response))
                .accessDeniedHandler((request, response, error) -> SecurityErrors.forbidden(response)));
        }
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.corsAllowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
        cors.setExposedHeaders(List.of("Location", "Content-Disposition"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    static void validateConfiguration(SecurityProperties properties, Environment environment, BlockchainProperties blockchain) {
        for (String origin : properties.corsAllowedOrigins()) {
            URI uri = validHttpUri(origin, "CORS origin");
            if (!(uri.getPath() == null || uri.getPath().isEmpty()) || uri.getQuery() != null
                || uri.getFragment() != null || origin.endsWith("/")) {
                throw new IllegalStateException("CORS origins must be exact origins without paths or wildcards");
            }
        }
        if (!properties.demoMode()) {
            if (properties.oidcIssuerUri() == null || properties.oidcIssuerUri().isBlank()
                || properties.audience() == null || properties.audience().isBlank()) {
                throw new IllegalStateException("JWT mode requires OIDC_ISSUER_URI and OIDC_AUDIENCE; demo mode must be selected explicitly for local use");
            }
            validHttpUri(properties.oidcIssuerUri(), "OIDC issuer");
            return;
        }

        if (properties.corsAllowedOrigins().stream().map(URI::create)
            .anyMatch(origin -> !LOOPBACK_HOSTS.contains(origin.getHost()))) {
            throw new IllegalStateException("Demo security only permits loopback CORS origins");
        }

        Set<String> allowedProfiles = Set.of("local", "test", "hardhat");
        List<String> profiles = Arrays.asList(environment.getActiveProfiles());
        if (profiles.stream().noneMatch(profile -> profile.equals("local") || profile.equals("test"))
            || profiles.stream().anyMatch(profile -> !allowedProfiles.contains(profile))) {
            throw new IllegalStateException("Demo security is restricted to local/test profiles");
        }
        if (!Set.of("127.0.0.1", "::1", "[::1]").contains(environment.getProperty("server.address", ""))) {
            throw new IllegalStateException("Demo security requires server.address to bind explicitly to loopback");
        }
        if (!"none".equalsIgnoreCase(environment.getProperty("server.forward-headers-strategy", "none"))) {
            throw new IllegalStateException("Demo security cannot trust forwarded proxy headers");
        }
        if (!"mock".equalsIgnoreCase(environment.getProperty("miscobros.notifications.delivery.provider", ""))) {
            throw new IllegalStateException("Demo security requires mock notification delivery");
        }
        if (blockchain.enabled()) {
            URI rpc = validHttpUri(blockchain.rpcUrl(), "Demo blockchain RPC");
            if (blockchain.chainId() != 31337 || !LOOPBACK_HOSTS.contains(rpc.getHost())) {
                throw new IllegalStateException("Demo security only permits the local Hardhat chain 31337");
            }
        }
    }

    private static URI validHttpUri(String value, String label) {
        try {
            URI uri = URI.create(value);
            boolean loopback = LOOPBACK_HOSTS.contains(uri.getHost());
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null
                || !("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()) && loopback)) {
                throw new IllegalArgumentException();
            }
            return uri;
        } catch (RuntimeException error) {
            throw new IllegalStateException(label + " must use HTTPS, or HTTP on loopback, without credentials, query or fragment");
        }
    }
}
