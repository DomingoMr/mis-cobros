package com.miscobros.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.miscobros.blockchain.config.BlockchainProperties;
import com.miscobros.security.CurrentIdentity;
import com.miscobros.security.RequestIdentity;
import com.miscobros.security.SecurityTokenValidators;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** Real RSA-signed bearer tokens through the HTTP security chain, without an external IdP. */
class SecurityConfigTests {
    private static final String ISSUER = "https://identity.example.test/issuer";
    private static final String AUDIENCE = "notifications-api";
    private static final KeyPair SIGNING_KEY = signingKey();
    private static final JwtEncoder ENCODER = encoder(SIGNING_KEY);

    @AfterEach
    void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test
    void missingBearerCannotReadOrWriteAndDoesNotCreateASession() {
        jwtHttp(http -> {
            http.perform(get("/api/v1/security-probe")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(header().doesNotExist("Set-Cookie"));
            http.perform(post("/api/v1/security-probe")).andExpect(status().isUnauthorized());
        });
    }

    @Test
    void validSignedTokenProvidesItsOrganizationAndSubjectRatherThanCallerHeaders() {
        jwtHttp(http -> http.perform(get("/api/v1/security-probe")
                .header("Authorization", "Bearer " + token(Map.of()))
                .header("X-Organization-Id", "other-org").header("X-Actor", "other-actor"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.organizationId").value("org-a"))
            .andExpect(jsonPath("$.actorId").value("operator-1"))
            .andExpect(jsonPath("$.demo").value(false)));
    }

    @Test
    void readScopeCannotMutate() {
        jwtHttp(http -> http.perform(post("/api/v1/security-probe")
                .header("Authorization", "Bearer " + token(Map.of("scope", "notifications:read"))))
            .andExpect(status().isForbidden()));
    }

    @Test
    void mutationsRequireReadAndWriteBecauseTheirResponsesContainCaseData() {
        jwtHttp(http -> {
            String bearer = "Bearer " + token(Map.of("scope", "notifications:write"));
            http.perform(post("/api/v1/security-probe").header("Authorization", bearer)).andExpect(status().isForbidden());
            http.perform(get("/api/v1/security-probe").header("Authorization", bearer)).andExpect(status().isForbidden());
            http.perform(post("/api/v1/security-probe").header("Authorization", "Bearer " + token(Map.of())))
                .andExpect(status().isOk());
        });
    }

    @Test
    void authenticatedContextDoesNotRequireTheReadScope() {
        jwtHttp(http -> http.perform(get("/api/v1/security/context")
                .header("Authorization", "Bearer " + token(Map.of("scope", "unrelated"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.organizationId").value("org-a")));
    }

    @Test
    void missingOrUnrelatedScopeCannotRead() {
        jwtHttp(http -> {
            http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + token(Map.of("scope", "unrelated"))))
                .andExpect(status().isForbidden());
            http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + tokenRemoving("scope")))
                .andExpect(status().isForbidden());
        });
    }

    @Test
    void expiredTokenIsRejected() {
        rejects(Map.of("iat", Instant.now().minusSeconds(7200), "exp", Instant.now().minusSeconds(3600)));
    }

    @Test
    void futureNotBeforeIsRejected() { rejects(Map.of("nbf", Instant.now().plusSeconds(3600))); }

    @Test
    void notBeforeCanBeOmittedButExpiryCannot() {
        jwtHttp(http -> {
            http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + tokenRemoving("nbf")))
                .andExpect(status().isOk());
            http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + tokenRemoving("exp")))
                .andExpect(status().isUnauthorized());
        });
    }

    @Test
    void wrongIssuerIsRejected() { rejects(Map.of("iss", "https://attacker.example.test")); }

    @Test
    void wrongAudienceIsRejected() { rejects(Map.of("aud", List.of("different-service"))); }

    @Test
    void missingAudienceIsRejected() {
        jwtHttp(http -> http.perform(get("/api/v1/security-probe")
            .header("Authorization", "Bearer " + tokenRemoving("aud"))).andExpect(status().isUnauthorized()));
    }

    @Test
    void organizationMustBePresentAndAStringIdentifier() {
        jwtHttp(http -> {
            for (String token : List.of(tokenRemoving("organization_id"),
                token(Map.of("organization_id", List.of("org-a"))), token(Map.of("organization_id", "bad/org")),
                token(Map.of("organization_id", "a".repeat(65))))) {
                http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized());
            }
        });
    }

    @Test
    void jwtCannotClaimEitherReservedOrganization() {
        rejects(Map.of("organization_id", "demo-local"));
        rejects(Map.of("organization_id", "legacy-unassigned"));
    }

    @Test
    void subjectMustBePresentAndSafeForAuditStorage() {
        jwtHttp(http -> {
            for (String token : List.of(tokenRemoving("sub"), token(Map.of("sub", " ")),
                token(Map.of("sub", "a".repeat(121))), token(Map.of("sub", "spoof\nactor")))) {
                http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized());
            }
        });
    }

    @Test
    void wrongSignatureAndMalformedBearerAreRejectedWithoutLeakingDecoderErrors() {
        jwtHttp(http -> {
            String[] pieces = token(Map.of()).split("\\.");
            pieces[2] = (pieces[2].startsWith("A") ? "B" : "A") + pieces[2].substring(1);
            for (String value : List.of(String.join(".", pieces), "not-a-jwt")) {
                http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + value))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("A valid access token is required."));
            }
        });
    }

    @Test
    void sessionCookiesCannotReplaceABearerToken() {
        jwtHttp(http -> http.perform(get("/api/v1/security-probe")
            .header("Cookie", "JSESSIONID=pretend-session")).andExpect(status().isUnauthorized()));
    }

    @Test
    void onlyHealthIsPublicAndUnexpectedHttpMethodsAreDenied() {
        jwtHttp(http -> {
            http.perform(get("/actuator/health")).andExpect(status().isOk());
            http.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
            http.perform(put("/api/v1/security-probe").header("Authorization", "Bearer " + token(Map.of())))
                .andExpect(status().isForbidden());
        });
    }

    @Test
    void allowedCorsPreflightDoesNotNeedABearerButOtherOriginsAreRejected() {
        jwtHttp(http -> {
            http.perform(options("/api/v1/security-probe").header("Origin", "http://localhost:5173")
                    .header("Access-Control-Request-Method", "POST")
                    .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
            http.perform(options("/api/v1/security-probe").header("Origin", "https://attacker.example.test")
                    .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
        });
    }

    @Test
    void securityHeadersAndCachePolicyArePresent() {
        jwtHttp(http -> http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + token(Map.of())))
            .andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"))
            .andExpect(header().string("Referrer-Policy", "no-referrer"))
            .andExpect(header().string("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate")));
    }

    @Test
    void explicitLocalDemoUsesItsFixedIdentityWithoutIssuingACookie() {
        demoHttp(http -> http.perform(get("/api/v1/security-probe"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.organizationId").value("demo-local"))
            .andExpect(jsonPath("$.actorId").value("local-demo"))
            .andExpect(jsonPath("$.demo").value(true)).andExpect(header().doesNotExist("Set-Cookie")));
    }

    @Test
    void demoRejectsMalformedAndEvenOtherwiseValidBearerTokens() {
        demoHttp(http -> {
            http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer bad"))
                .andExpect(status().isUnauthorized());
            http.perform(get("/api/v1/security-probe").header("Authorization", "Bearer " + token(Map.of())))
                .andExpect(status().isUnauthorized());
        });
    }

    @Test
    void demoRejectsRemotePeersAndForwardedHeadersRatherThanTrustingThem() {
        demoHttp(http -> {
            http.perform(get("/api/v1/security-probe").with(request -> {
                request.setRemoteAddr("203.0.113.8"); return request;
            })).andExpect(status().isForbidden());
            http.perform(get("/api/v1/security-probe").header("Forwarded", "for=127.0.0.1"))
                .andExpect(status().isForbidden());
            http.perform(get("/api/v1/security-probe").header("X-Forwarded-For", "127.0.0.1"))
                .andExpect(status().isForbidden());
        });
    }

    @Test
    void jwtStartupDoesNotFallBackToDemoWhenItsConfigurationIsMissing() {
        new WebApplicationContextRunner().withUserConfiguration(TestWebConfiguration.class)
            .withPropertyValues("miscobros.security.mode=jwt", "miscobros.security.oidc-issuer-uri=", "miscobros.security.audience=")
            .run(context -> assertThat(context.getStartupFailure()).hasRootCauseMessage(
                "JWT mode requires OIDC_ISSUER_URI and OIDC_AUDIENCE; demo mode must be selected explicitly for local use"));
    }

    @Test
    void defaultSecurityModeIsJwt() {
        assertThat(new SecurityProperties(null, ISSUER, AUDIENCE, List.of()).mode()).isEqualTo("jwt");
    }

    @Test
    void demoCannotStartWithoutLocalProfileOrOnPublicBindOrBehindAProxy() {
        SecurityProperties demo = properties("demo");
        MockEnvironment valid = demoEnvironment();
        valid.setActiveProfiles("prod", "local");
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(demo, valid, blockchain(false, 31337, "")))
            .hasMessageContaining("local/test profiles");
        valid.setActiveProfiles("local");
        valid.setProperty("server.address", "0.0.0.0");
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(demo, valid, blockchain(false, 31337, "")))
            .hasMessageContaining("loopback");
        valid.setProperty("server.address", "127.0.0.1");
        valid.setProperty("server.forward-headers-strategy", "framework");
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(demo, valid, blockchain(false, 31337, "")))
            .hasMessageContaining("forwarded");
    }

    @Test
    void demoCannotCallRealNotificationProvidersOrPublicBlockchains() {
        MockEnvironment environment = demoEnvironment().withProperty("miscobros.notifications.delivery.provider", "aws");
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(properties("demo"), environment, blockchain(false, 31337, "")))
            .hasMessageContaining("mock");
        environment.setProperty("miscobros.notifications.delivery.provider", "mock");
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(properties("demo"), environment,
            blockchain(true, 137, "http://127.0.0.1:8545"))).hasMessageContaining("31337");
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(properties("demo"), environment,
            blockchain(true, 31337, "https://rpc.example.test"))).hasMessageContaining("31337");
    }

    @Test
    void corsWildcardsAndPlainHttpRemoteIssuersAreRejected() {
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(new SecurityProperties("jwt", ISSUER, AUDIENCE,
            List.of("*")), new MockEnvironment(), blockchain(false, 31337, ""))).hasMessageContaining("CORS origin");
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(new SecurityProperties("jwt", "http://identity.example.test", AUDIENCE,
            List.of()), new MockEnvironment(), blockchain(false, 31337, ""))).hasMessageContaining("OIDC issuer");
        assertThatThrownBy(() -> SecurityConfig.validateConfiguration(new SecurityProperties("demo", null, null,
            List.of("https://public.example.test")), demoEnvironment(), blockchain(false, 31337, "")))
            .hasMessageContaining("loopback CORS");
    }

    @Test
    void currentIdentityNeverInventsAnAnonymousOrganization() {
        CurrentIdentity identities = new CurrentIdentity();
        assertThatThrownBy(identities::current).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
        assertThat(identities.actorOrSystem()).isEqualTo("system");
        assertThatThrownBy(() -> new RequestIdentity("legacy-unassigned", "actor", false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RequestIdentity("demo-local", "actor", false)).isInstanceOf(IllegalArgumentException.class);
    }

    private static void rejects(Map<String, Object> overrides) {
        jwtHttp(http -> http.perform(get("/api/v1/security-probe")
            .header("Authorization", "Bearer " + token(overrides))).andExpect(status().isUnauthorized()));
    }

    private static SecurityProperties properties(String mode) {
        return new SecurityProperties(mode, ISSUER, AUDIENCE, List.of("http://localhost:5173"));
    }

    private static MockEnvironment demoEnvironment() {
        MockEnvironment environment = new MockEnvironment().withProperty("server.address", "127.0.0.1")
            .withProperty("miscobros.notifications.delivery.provider", "mock");
        environment.setActiveProfiles("local");
        return environment;
    }

    private static BlockchainProperties blockchain(boolean enabled, long chainId, String rpc) {
        return new BlockchainProperties(enabled, chainId, rpc, "", "", "", 250000, "");
    }

    private static WebApplicationContextRunner runner() {
        return new WebApplicationContextRunner().withUserConfiguration(OfflineDecoder.class, TestWebConfiguration.class)
            .withPropertyValues("miscobros.security.mode=jwt", "miscobros.security.oidc-issuer-uri=" + ISSUER,
                "miscobros.security.audience=" + AUDIENCE, "miscobros.security.cors-allowed-origins=http://localhost:5173",
                "spring.profiles.active=test", "server.address=127.0.0.1", "miscobros.notifications.delivery.provider=mock");
    }

    private static void jwtHttp(HttpChecks checks) { runHttp(runner(), checks); }
    private static void demoHttp(HttpChecks checks) {
        runHttp(runner().withPropertyValues("miscobros.security.mode=demo"), checks);
    }

    private static void runHttp(WebApplicationContextRunner runner, HttpChecks checks) {
        runner.run(context -> {
            assertThat(context.getStartupFailure()).isNull();
            MockMvc http = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean(FilterChainProxy.class)).build();
            checks.check(http);
        });
    }

    @FunctionalInterface
    private interface HttpChecks { void check(MockMvc http) throws Exception; }

    private static String token(Map<String, Object> overrides) { return token(overrides, null); }
    private static String tokenRemoving(String claim) { return token(Map.of(), claim); }
    private static String token(Map<String, Object> overrides, String remove) {
        Instant now = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", ISSUER); claims.put("aud", List.of(AUDIENCE)); claims.put("sub", "operator-1");
        claims.put("iat", now.minusSeconds(5)); claims.put("nbf", now.minusSeconds(5)); claims.put("exp", now.plusSeconds(120));
        claims.put("organization_id", "org-a"); claims.put("scope", "notifications:read notifications:write");
        claims.putAll(overrides);
        if (remove != null) claims.remove(remove);
        JwtClaimsSet payload = JwtClaimsSet.builder().claims(values -> values.putAll(claims)).build();
        return ENCODER.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), payload)).getTokenValue();
    }

    private static KeyPair signingKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception error) { throw new IllegalStateException(error); }
    }

    private static JwtEncoder encoder(KeyPair pair) {
        RSAKey key = new RSAKey.Builder((RSAPublicKey) pair.getPublic()).privateKey((RSAPrivateKey) pair.getPrivate()).keyID("test-key").build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class OfflineDecoder {
        @Bean
        JwtDecoder jwtDecoder(SecurityProperties properties) {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) SIGNING_KEY.getPublic()).build();
            decoder.setJwtValidator(SecurityTokenValidators.create(properties.oidcIssuerUri(), properties.audience()));
            return decoder;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, CurrentIdentity.class})
    static class TestWebConfiguration {
        @Bean BlockchainProperties blockchainProperties() { return blockchain(false, 31337, ""); }
        @Bean ProbeController probeController(CurrentIdentity identities) { return new ProbeController(identities); }
    }

    @RestController
    @TestComponent
    static class ProbeController {
        private final CurrentIdentity identities;
        ProbeController(CurrentIdentity identities) { this.identities = identities; }
        @GetMapping({"/api/v1/security-probe", "/api/v1/security/context"})
        public RequestIdentity read() { return identities.current(); }
        @PostMapping("/api/v1/security-probe")
        public RequestIdentity write() { return identities.current(); }
        @GetMapping("/actuator/health") public Map<String, String> health() { return Map.of("status", "UP"); }
        @GetMapping("/actuator/info") public Map<String, String> info() { return Map.of("private", "info"); }
    }
}
