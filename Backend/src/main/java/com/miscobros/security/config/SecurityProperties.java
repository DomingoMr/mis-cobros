package com.miscobros.security.config;

import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("miscobros.security")
public record SecurityProperties(
    @DefaultValue("jwt") String mode,
    String oidcIssuerUri,
    String audience,
    @DefaultValue({"http://localhost:5173", "http://127.0.0.1:5173"}) List<String> corsAllowedOrigins
) {
    public SecurityProperties {
        mode = mode == null ? "jwt" : mode.strip().toLowerCase(Locale.ROOT);
        if (!mode.equals("jwt") && !mode.equals("demo")) {
            throw new IllegalArgumentException("Security mode must be jwt or demo");
        }
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
    }

    public boolean demoMode() { return mode.equals("demo"); }
}
