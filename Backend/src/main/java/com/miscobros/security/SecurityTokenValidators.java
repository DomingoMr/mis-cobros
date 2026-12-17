package com.miscobros.security;

import java.time.Duration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;

/** Shared by the issuer-backed decoder and offline tests with genuinely signed JWTs. */
public final class SecurityTokenValidators {
    private SecurityTokenValidators() { }

    public static OAuth2TokenValidator<Jwt> create(String issuer, String audience) {
        if (issuer == null || issuer.isBlank() || audience == null || audience.isBlank()) {
            throw new IllegalArgumentException("JWT issuer and audience are required");
        }
        JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ofSeconds(30));
        timestamps.setAllowEmptyExpiryClaim(false);
        timestamps.setAllowEmptyNotBeforeClaim(true);
        return new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer(issuer), timestamps, new JwtAudienceValidator(audience),
            new JwtClaimValidator<Object>("organization_id", SecurityTokenValidators::allowedJwtOrganization),
            new JwtClaimValidator<Object>("sub", SecurityTokenValidators::validSubject));
    }

    public static boolean validOrganizationId(Object value) {
        return value instanceof String text && text.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    }

    public static boolean validSubject(Object value) {
        return value instanceof String text && !text.isBlank() && text.length() <= 120
            && text.codePoints().noneMatch(Character::isISOControl);
    }

    private static boolean allowedJwtOrganization(Object value) {
        return validOrganizationId(value) && !"demo-local".equals(value) && !"legacy-unassigned".equals(value);
    }
}
