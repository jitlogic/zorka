package com.jitlogic.zico.app.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class SecurityModeTest {

    @Test
    void localWithoutRegistrations() {
        MockEnvironment env = new MockEnvironment();

        assertThat(SecurityMode.of(env)).isEqualTo(SecurityMode.LOCAL);
        assertThat(SecurityMode.registrationIds(env)).isEmpty();
    }

    @Test
    void disabledWhenEnabledIsFalse() {
        MockEnvironment env = new MockEnvironment().withProperty("zico.security.enabled", "false");

        assertThat(SecurityMode.of(env)).isEqualTo(SecurityMode.DISABLED);
    }

    @Test
    void ssoWhenARegistrationIsConfigured() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.security.oauth2.client.registration.github.client-id", "x")
                .withProperty("spring.security.oauth2.client.registration.github.client-secret", "y");

        assertThat(SecurityMode.of(env)).isEqualTo(SecurityMode.SSO);
        assertThat(SecurityMode.registrationIds(env)).containsExactly("github");
    }

    @Test
    void registrationIdsAreDistinctAndSorted() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.security.oauth2.client.registration.google.client-id", "x")
                .withProperty("spring.security.oauth2.client.registration.github.client-id", "x")
                .withProperty("spring.security.oauth2.client.registration.github.client-secret", "y")
                .withProperty("spring.security.oauth2.client.provider.gitlab.issuer-uri", "https://gitlab.com");

        assertThat(SecurityMode.registrationIds(env)).containsExactly("github", "google");
    }

    @Test
    void disabledWinsOverARegistration() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("zico.security.enabled", "false")
                .withProperty("spring.security.oauth2.client.registration.github.client-id", "x");

        assertThat(SecurityMode.of(env)).isEqualTo(SecurityMode.DISABLED);
    }

    @Test
    void moreThanOneRegistrationIsRejectedNamingEveryId() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.security.oauth2.client.registration.google.client-id", "x")
                .withProperty("spring.security.oauth2.client.registration.github.client-id", "x");

        assertThatThrownBy(() -> SecurityMode.of(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exactly one OAuth2 registration")
                .hasMessageContaining("found 2: github, google");
    }

    @Test
    void moreThanOneRegistrationIsIgnoredWhenDisabled() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("zico.security.enabled", "false")
                .withProperty("spring.security.oauth2.client.registration.google.client-id", "x")
                .withProperty("spring.security.oauth2.client.registration.github.client-id", "x");

        assertThat(SecurityMode.of(env)).isEqualTo(SecurityMode.DISABLED);
    }
}
