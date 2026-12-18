package com.jitlogic.zico.app.security.sso;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.security.SecurityProbeController;
import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.app.security.sso.SsoBrowser.Hop;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import no.nav.security.mock.oauth2.MockOAuth2Server;
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * SSO Mode with a non-OIDC OAuth2 registration: {@code github} (Spring's GitHub defaults, no {@code openid} scope)
 * whose endpoints point at mock-oauth2-server, so the user comes from the userinfo endpoint as plain attributes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SecurityProbeController.class)
class SsoModeOAuth2Test {

    static final String REG = "github";
    static final String ISSUER = "gh";
    static final String CLIENT_ID = "zico-gh";
    static final MockOAuth2Server MOCK = new MockOAuth2Server();

    static {
        MOCK.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
        String registration = "spring.security.oauth2.client.registration." + REG;
        registry.add(registration + ".client-id", () -> CLIENT_ID);
        registry.add(registration + ".client-secret", () -> "zico-secret");
        String provider = "spring.security.oauth2.client.provider." + REG;
        registry.add(provider + ".authorization-uri", () -> MOCK.authorizationEndpointUrl(ISSUER).toString());
        registry.add(provider + ".token-uri", () -> MOCK.tokenEndpointUrl(ISSUER).toString());
        registry.add(provider + ".user-info-uri", () -> MOCK.userInfoUrl(ISSUER).toString());
        registry.add(provider + ".user-name-attribute", () -> "sub");
        registry.add("zico.security.oauth2.rules[0].role", () -> "ADMIN");
        registry.add("zico.security.oauth2.rules[0].logins[0]", () -> "octocat");
        registry.add("zico.security.oauth2.rules[1].role", () -> "USER");
        registry.add("zico.security.oauth2.rules[1].email-domains[0]", () -> "example.com");
    }

    @AfterAll
    static void stopMock() {
        MOCK.shutdown();
    }

    @Value("${local.server.port}")
    int port;

    String origin() {
        return "http://localhost:" + port;
    }

    Hop signIn(SsoBrowser browser, String path, String subject, Map<String, Object> attributes) throws Exception {
        MOCK.enqueueCallback(new DefaultOAuth2TokenCallback(ISSUER, subject, "JWT", List.of(CLIENT_ID), attributes,
                3600));
        return browser.land(path);
    }

    @Test
    void loginsRuleMatchesTheLoginAttribute() throws Exception {
        Hop whoami = signIn(new SsoBrowser(origin()), "/probe/whoami", "583231",
                Map.of("login", "octocat", "email", "octo@other.org"));

        assertThat(whoami.uri().getPath()).isEqualTo("/probe/whoami");
        assertThat(whoami.status()).isEqualTo(200);
        assertThat(whoami.body()).contains("ROLE_ADMIN");
    }

    @Test
    void emailDomainsRuleDoesNotMatchANonOidcUser() throws Exception {
        Hop whoami = signIn(new SsoBrowser(origin()), "/probe/whoami", "1001",
                Map.of("login", "someone", "email", "someone@example.com", "email_verified", true));

        assertThat(whoami.status()).isEqualTo(403);
    }

    @Test
    void logoutGoesToTheSignedOutPage() throws Exception {
        SsoBrowser browser = new SsoBrowser(origin());
        Hop home = signIn(browser, "/", "583231", Map.of("login", "octocat"));
        assertThat(home.status()).isEqualTo(200);

        HttpResponse<String> logout = browser.ui().postForm("/logout",
                Map.of("_csrf", SsoBrowser.csrfMeta(home.body())));

        assertThat(logout.statusCode()).isEqualTo(302);
        assertThat(logout.headers().firstValue("Location")).hasValue("/signed-out");

        Hop signedOut = browser.open("/signed-out").get(0);
        assertThat(signedOut.status()).isEqualTo(200);
        assertThat(signedOut.main()).contains("href=\"/\"")
                .doesNotContain("<script").doesNotContainIgnoringCase("http-equiv");
        assertThat(signedOut.body()).doesNotContainIgnoringCase("http-equiv=\"refresh\"");
        assertThat(browser.open("/").get(0).location()).isEqualTo("/oauth2/authorization/" + REG);
    }
}
