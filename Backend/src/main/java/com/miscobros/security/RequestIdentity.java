package com.miscobros.security;

/** Identity obtained from a verified access token or the restricted local demo filter. */
public record RequestIdentity(String organizationId, String actorId, boolean demo) {
    public RequestIdentity {
        if (!SecurityTokenValidators.validOrganizationId(organizationId)
            || "legacy-unassigned".equals(organizationId)
            || !SecurityTokenValidators.validSubject(actorId)) {
            throw new IllegalArgumentException("Invalid authenticated identity");
        }
        if (!demo && "demo-local".equals(organizationId)) {
            throw new IllegalArgumentException("Reserved organization identifier");
        }
    }

    public static RequestIdentity localDemo() {
        return new RequestIdentity("demo-local", "local-demo", true);
    }
}
