package com.opendatajungle.knowledge.api.infra.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrentUserIdCacheTest {
    private static final UUID ALICE_ID = UUID.randomUUID();
    private static final UUID BOB_ID = UUID.randomUUID();

    private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    private CurrentUserIdCache cache;

    @BeforeEach
    void setUp() {
        context.register(CurrentUserIdCache.class);
        context.refresh();
        cache = context.getBean(CurrentUserIdCache.class);
        givenNewRequest();
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        context.close();
    }

    @Test
    @DisplayName("get : Caller is resolved once per request")
    void get_shouldResolveTheUserOnce_withinARequest() {
        // Given
        UUID firstResolution = cache.get(() -> ALICE_ID);

        // Pre-Checks: the first call did resolve alice, so the second one answering alice means something
        assertThat(firstResolution).isEqualTo(ALICE_ID);

        // When & Then
        assertThat(cache.get(() -> BOB_ID)).isEqualTo(ALICE_ID);
    }

    @Test
    @DisplayName("get : New request does not see previous user")
    void get_shouldNotLeakTheUserToTheNextRequest() {
        // Given
        cache.get(() -> ALICE_ID);

        // When
        givenNewRequest();

        // Then
        assertThat(cache.get(() -> BOB_ID)).isEqualTo(BOB_ID);
    }

    @Test
    @DisplayName("get : Failed resolution is not cached")
    void get_shouldNotRememberAFailedResolution() {
        // Given
        assertThatThrownBy(() -> cache.get(() -> {
            throw new IllegalStateException("unavailable");
        })).isInstanceOf(IllegalStateException.class);

        // When & Then
        assertThat(cache.get(() -> ALICE_ID)).isEqualTo(ALICE_ID);
    }

    private static void givenNewRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }
}
