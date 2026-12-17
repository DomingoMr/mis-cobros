package com.miscobros.security.config;

import com.miscobros.security.CurrentIdentity;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SecurityContextController {
    private final CurrentIdentity identity;
    private final boolean manualNotifications;

    public SecurityContextController(CurrentIdentity identity,
        @Value("${miscobros.notifications.manual-enabled:false}") boolean manualNotifications) {
        this.identity = identity;
        this.manualNotifications = manualNotifications;
    }

    @GetMapping("/api/v1/security/context")
    public Context context() {
        var current = identity.current();
        List<String> scopes = SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
            .map(authority -> authority.getAuthority())
            .filter(value -> value.startsWith("SCOPE_"))
            .map(value -> value.substring(6)).sorted().toList();
        return new Context(current.actorId(), current.organizationId(), scopes,
            current.demo() ? "demo" : "jwt", manualNotifications);
    }

    public record Context(String subject, String organizationId, List<String> scopes,
        String mode, boolean manualNotificationsEnabled) { }
}
