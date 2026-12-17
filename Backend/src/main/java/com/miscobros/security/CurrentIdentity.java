package com.miscobros.security;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class CurrentIdentity {
    public RequestIdentity current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!authenticated(authentication)) {
            throw new AuthenticationCredentialsNotFoundException("An authenticated request identity is required");
        }
        if (authentication.getPrincipal() instanceof RequestIdentity identity) {
            return identity;
        }
        if (authentication.getPrincipal() instanceof Jwt jwt) {
            return new RequestIdentity(jwt.getClaimAsString("organization_id"), jwt.getSubject(), false);
        }
        throw new AuthenticationCredentialsNotFoundException("Unsupported request identity");
    }

    /** Background workers have no user authentication and are recorded explicitly as system work. */
    public String actorOrSystem() {
        return authenticated(SecurityContextHolder.getContext().getAuthentication()) ? current().actorId() : "system";
    }

    private static boolean authenticated(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
            && !(authentication instanceof AnonymousAuthenticationToken);
    }
}
