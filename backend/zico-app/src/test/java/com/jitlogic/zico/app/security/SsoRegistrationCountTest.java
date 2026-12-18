package com.jitlogic.zico.app.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** SSO Mode configuration errors fail startup with a message that says what to fix. */
class SsoRegistrationCountTest {

    @Test
    void twoRegistrationsFailStartupNamingBoth() {
        assertThatThrownBy(() -> GeneratedAdminTest.start(
                        "spring.security.oauth2.client.registration.github.client-id=gh-id",
                        "spring.security.oauth2.client.registration.github.client-secret=gh-secret",
                        "spring.security.oauth2.client.registration.google.client-id=g-id",
                        "spring.security.oauth2.client.registration.google.client-secret=g-secret").close())
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("exactly one OAuth2 registration")
                .hasMessageContaining("github")
                .hasMessageContaining("google");
    }

    @Test
    void aRuleWithoutConditionsFailsStartupNamingItsIndex() {
        assertThatThrownBy(() -> GeneratedAdminTest.start(
                        "spring.security.oauth2.client.registration.github.client-id=gh-id",
                        "spring.security.oauth2.client.registration.github.client-secret=gh-secret",
                        "zico.security.oauth2.rules[0].role=USER").close())
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("zico.security.oauth2.rules[0]");
    }
}
