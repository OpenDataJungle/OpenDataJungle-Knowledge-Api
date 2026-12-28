package com.opendatajungle.knowledge.api.infra.service;

import org.springframework.context.annotation.ScopedProxyMode;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

import java.util.UUID;
import java.util.function.Supplier;

@Component
@RequestScope(proxyMode = ScopedProxyMode.TARGET_CLASS)
public class CurrentUserIdCache {
    private UUID userId;

    public UUID get(Supplier<UUID> resolver) {
        if (userId == null) {
            userId = resolver.get();
        }
        return userId;
    }
}
