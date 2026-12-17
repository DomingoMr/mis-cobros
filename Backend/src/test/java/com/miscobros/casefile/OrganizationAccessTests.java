package com.miscobros.casefile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miscobros.security.SecurityTokenValidators;
import com.miscobros.security.config.SecurityProperties;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import jakarta.servlet.http.Cookie;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Signed bearer tokens through the real HTTP chain and SQL organization boundaries. */
@ActiveProfiles("test")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@Import(OrganizationAccessTests.OfflineDecoder.class)
@SpringBootTest(properties = {
    "miscobros.security.mode=jwt",
    "miscobros.security.oidc-issuer-uri=http://127.0.0.1:18081/issuer",
    "miscobros.security.audience=notifications-api",
    "miscobros.security.rate-limit-enabled=false",
    "miscobros.notifications.manual-enabled=false",
    "miscobros.notifications.simulation.enabled=false",
    "miscobros.notifications.recovery.delay-ms=3600000",
    "miscobros.blockchain.enabled=false"
})
class OrganizationAccessTests {
    private static final String API = "/api/v1/case-files";
    private static final String ISSUER = "http://127.0.0.1:18081/issuer";
    private static final String AUDIENCE = "notifications-api";
    private static final String READ = "notifications:read";
    private static final String WRITE = "notifications:write";
    private static final KeyPair SIGNING_KEY = signingKey();
    private static final JwtEncoder ENCODER = encoder();

    @Autowired private MockMvc http;
    @Autowired private ObjectMapper mapper;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void protectedResourcesRequireBearerEvenWhenACookieContainsAValidToken() throws Exception {
        String jwt = token(organization(), "cookie-user", READ + " " + WRITE);

        http.perform(get(API)).andExpect(status().isUnauthorized())
            .andExpect(header().doesNotExist("Set-Cookie"));
        http.perform(get(API).cookie(new Cookie("Authorization", "Bearer " + jwt), new Cookie("SESSION", jwt)))
            .andExpect(status().isUnauthorized());
        http.perform(post(API).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", UUID.randomUUID().toString()).content(body("No bearer", LocalDate.now())))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void readScopeCanReadItsOwnCaseAndPdfButCannotMutate() throws Exception {
        String organization = organization();
        String created = create(organization, UUID.randomUUID().toString(), body("Read access", LocalDate.now()));
        String readOnly = bearer(organization, "reader", READ);

        http.perform(get(API).header("Authorization", readOnly)).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(created));
        http.perform(get(API + "/" + created).header("Authorization", readOnly))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(created));
        http.perform(get(API + "/" + created + "/pdf").header("Authorization", readOnly))
            .andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF));
        http.perform(post(API + "/" + created + "/pause").header("Authorization", readOnly))
            .andExpect(status().isForbidden());
        http.perform(post(API + "/" + created + "/pause").header("Authorization", bearer(organization, "write-only", WRITE)))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select status from case_files where id = ?", String.class, UUID.fromString(created)))
            .isEqualTo("ACTIVE");
    }

    @Test
    void creationUsesTheVerifiedOrganizationAndActorRatherThanSpoofedHeaders() throws Exception {
        String organization = organization();
        String actor = "actor-" + UUID.randomUUID();
        String response = http.perform(post(API).header("Authorization", bearer(organization, actor, READ + " " + WRITE))
                .header("X-Organization-Id", organization()).header("X-Actor", "spoofed-actor")
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content(body("Verified identity", LocalDate.now())))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(mapper.readTree(response).get("id").asText());

        assertThat(jdbc.queryForObject("select organization_id from case_files where id = ?", String.class, id))
            .isEqualTo(organization);
        assertThat(jdbc.queryForObject("select actor from audit_log where aggregate_id = ? and action = 'CASE_FILE_CREATED'",
                String.class, id)).isEqualTo(actor);
    }

    @Test
    void anotherOrganizationCannotEnumerateReadDownloadOrMutateACase() throws Exception {
        String owner = organization();
        String other = organization();
        String id = create(owner, UUID.randomUUID().toString(), body("Organization boundary", LocalDate.now()));
        String unauthorizedOrganization = bearer(other, "other-operator", READ + " " + WRITE);

        http.perform(get(API).header("Authorization", unauthorizedOrganization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        for (String suffix : List.of("", "/pdf")) {
            http.perform(get(API + "/" + id + suffix).header("Authorization", unauthorizedOrganization))
                .andExpect(status().isNotFound());
        }
        for (String action : List.of("pause", "resume", "cancel", "close", "notifications/simulate?sequenceNumber=1")) {
            http.perform(post(API + "/" + id + "/" + action).header("Authorization", unauthorizedOrganization))
                .andExpect(status().isNotFound());
        }
        http.perform(get(API + "/" + id).header("Authorization", unauthorizedOrganization)
                .header("X-Organization-Id", owner)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select status from case_files where id = ?", String.class, UUID.fromString(id)))
            .isEqualTo("ACTIVE");
    }

    @Test
    void idempotencyIsScopedToOrganizationAndStillRejectsDifferentContent() throws Exception {
        String firstOrganization = organization();
        String secondOrganization = organization();
        String key = UUID.randomUUID().toString();
        String request = body("Scoped idempotency", LocalDate.now());

        String first = create(firstOrganization, key, request);
        assertThat(create(firstOrganization, key, request)).isEqualTo(first);
        assertThat(create(secondOrganization, key, request)).isNotEqualTo(first);
        http.perform(post(API).header("Authorization", bearer(firstOrganization, "operator", READ + " " + WRITE))
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content(request.replace("Scoped idempotency", "Different content")))
            .andExpect(status().isConflict());
        assertThat(countCases(firstOrganization)).isEqualTo(1);
        assertThat(countCases(secondOrganization)).isEqualTo(1);
    }

    @Test
    void listIsBoundedAndRejectsOutOfRangePaginationParameters() throws Exception {
        String organization = organization();
        for (int index = 0; index < 3; index++)
            create(organization, UUID.randomUUID().toString(), body("Page " + index, LocalDate.now()));
        String read = bearer(organization, "reader", READ);

        http.perform(get(API).header("Authorization", read).param("limit", "2"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        http.perform(get(API).header("Authorization", read).param("limit", "2").param("offset", "2"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        for (String limit : List.of("0", "-1", "201"))
            http.perform(get(API).header("Authorization", read).param("limit", limit)).andExpect(status().isBadRequest());
        for (String offset : List.of("-1", "10001"))
            http.perform(get(API).header("Authorization", read).param("offset", offset)).andExpect(status().isBadRequest());
    }

    @Test
    void farFutureDeadlineIsRejectedBeforePersistingAnyRows() throws Exception {
        String organization = organization();

        http.perform(post(API).header("Authorization", bearer(organization, "operator", READ + " " + WRITE))
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content(body("Excessive calendar", LocalDate.of(9999, 12, 31))))
            .andExpect(status().isBadRequest());

        assertThat(countCases(organization)).isZero();
    }

    @Test
    void oversizedJsonBodyIsRejectedBeforeValidationOrPersistence() throws Exception {
        String organization = organization();

        http.perform(post(API).header("Authorization", bearer(organization, "operator", READ + " " + WRITE))
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"padding\":\"" + "x".repeat(128 * 1024) + "\"}"))
            .andExpect(status().isPayloadTooLarge());

        assertThat(countCases(organization)).isZero();
    }

    @Test
    void rejectedPersonalInputAndMalformedJsonAreAbsentFromResponsesAndLogs(CapturedOutput output) throws Exception {
        String organization = organization();
        String writer = bearer(organization, "operator", READ + " " + WRITE);
        String marker = "private-rejected-marker-" + UUID.randomUUID();
        String invalidEmail = body("Input validation", LocalDate.now())
            .replace("recipient@example.invalid", marker);

        String validationResponse = http.perform(post(API).header("Authorization", writer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content(invalidEmail))
            .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        String malformedResponse = http.perform(post(API).header("Authorization", writer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"caseFile\":{\"subject\":\"" + marker + "\""))
            .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();

        assertThat(validationResponse).doesNotContain(marker);
        assertThat(malformedResponse).doesNotContain(marker);
        assertThat(output.getAll()).doesNotContain(marker);
        assertThat(countCases(organization)).isZero();
    }

    @Test
    void manualNotificationCapabilityCanBeDisabledEvenForAnAuthorizedWriter() throws Exception {
        String organization = organization();
        String id = create(organization, UUID.randomUUID().toString(), body("Manual capability", LocalDate.now()));
        String writer = bearer(organization, "operator", READ + " " + WRITE);

        http.perform(post(API + "/" + id + "/notifications/simulate").param("sequenceNumber", "1")
                .header("Authorization", writer)).andExpect(status().isForbidden());
        http.perform(get("/api/v1/security/context").header("Authorization", writer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.manualNotificationsEnabled").value(false));
        assertThat(jdbc.queryForObject("select count(*) from case_file_notification_schedule where case_file_id = ? and status = 'SENT'",
                Long.class, UUID.fromString(id))).isZero();
    }

    @Test
    void signedIdentityWithoutScopesCanDiscoverContextButCannotReadCases() throws Exception {
        String organization = organization();
        String token = bearer(organization, "scopeless-user", "");

        http.perform(get("/api/v1/security/context").header("Authorization", token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.organizationId").value(organization))
            .andExpect(jsonPath("$.scopes.length()").value(0));
        http.perform(get(API).header("Authorization", token)).andExpect(status().isForbidden());
    }

    private String create(String organization, String key, String body) throws Exception {
        String response = http.perform(post(API).header("Authorization", bearer(organization, "operator", READ + " " + WRITE))
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(response).get("id").asText();
    }

    private long countCases(String organization) {
        return jdbc.queryForObject("select count(*) from case_files where organization_id = ?", Long.class, organization);
    }

    private static String body(String subject, LocalDate deadline) {
        return """
            {
              "caseFile": {"caseNumber":"SEC-%s", "procedureType":"Prueba", "documentCategory":"Prueba",
                "subject":"%s", "description":"Datos sinteticos", "responsibleUnit":"Pruebas", "responsiblePerson":"Persona de prueba"},
              "recipient": {"name":"Destinatario sintetico", "taxId":"TEST-LOCAL", "postalAddress":"Direccion ficticia",
                "email":"recipient@example.invalid", "phone":"+34000000000"},
              "sender": {"administrationName":"Entidad ficticia", "unitName":"Pruebas", "email":"sender@example.invalid", "phone":"+34000000000"},
              "communication": {"title":"Aviso de prueba", "body":"Contenido sintetico", "templateName":"Prueba",
                "priority":"NORMAL", "responseDeadline":"%s"},
              "evidenceNoticeAccepted":true
            }
            """.formatted(UUID.randomUUID(), subject, deadline);
    }

    private static String organization() { return "org-" + UUID.randomUUID(); }
    private static String bearer(String organization, String actor, String scope) { return "Bearer " + token(organization, actor, scope); }

    private static String token(String organization, String actor, String scope) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCE)).subject(actor)
            .issuedAt(now.minusSeconds(5)).notBefore(now.minusSeconds(5)).expiresAt(now.plusSeconds(300))
            .claim("organization_id", organization).claim("scope", scope).build();
        return ENCODER.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }

    private static KeyPair signingKey() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception error) { throw new IllegalStateException(error); }
    }

    private static JwtEncoder encoder() {
        var key = new RSAKey.Builder((RSAPublicKey) SIGNING_KEY.getPublic())
            .privateKey((RSAPrivateKey) SIGNING_KEY.getPrivate()).keyID("organization-access-test").build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class OfflineDecoder {
        @Bean
        @Primary
        JwtDecoder offlineOrganizationJwtDecoder(SecurityProperties properties) {
            var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) SIGNING_KEY.getPublic()).build();
            decoder.setJwtValidator(SecurityTokenValidators.create(properties.oidcIssuerUri(), properties.audience()));
            return decoder;
        }
    }
}
