package com.jitlogic.zico.app.security.sso;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.ExternalUrls;
import com.jitlogic.zico.app.security.SecurityProbeController;
import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.app.security.sso.SsoBrowser.Hop;
import com.jitlogic.zico.console.InlineCode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import no.nav.security.mock.oauth2.MockOAuth2Server;
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/** SSO Mode with an OIDC provider (mock-oauth2-server, in process), over real HTTP. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SecurityProbeController.class)
class SsoModeOidcTest {

    static final String REG = "mock";
    static final String CLIENT_ID = "zico-client";
    static final String LOGIN_URL = "/oauth2/authorization/" + REG;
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
        registry.add(registration + ".scope", () -> "openid,profile,email");
        registry.add("spring.security.oauth2.client.provider." + REG + ".issuer-uri",
                () -> MOCK.issuerUrl(REG).toString());
        registry.add("zico.security.oauth2.rules[0].role", () -> "USER");
        registry.add("zico.security.oauth2.rules[0].email-domains[0]", () -> "example.com");
        registry.add("zico.security.oauth2.rules[1].role", () -> "ADMIN");
        registry.add("zico.security.oauth2.rules[1].groups[0]", () -> "zico-admins");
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

    /** The provider signs in the next user with these claims (in ID token, access token and userinfo). */
    static void nextUser(String subject, Map<String, Object> claims) {
        MOCK.enqueueCallback(new DefaultOAuth2TokenCallback(REG, subject, "JWT", List.of(CLIENT_ID), claims, 3600));
    }

    static Map<String, Object> verifiedEmail(String email) {
        return Map.of("email", email, "email_verified", true, "preferred_username", email);
    }

    /** A browser that went through the sign-in flow starting at {@code path}; returns its last hop. */
    Hop signIn(SsoBrowser browser, String path, String subject, Map<String, Object> claims) throws Exception {
        nextUser(subject, claims);
        return browser.land(path);
    }

    // --- redirects to the provider

    @Test
    void unauthenticatedPageGoesToTheRegistrationThenToTheProvider() throws Exception {
        List<Hop> hops = new SsoBrowser(origin()).open("/");

        assertThat(hops.get(0).status()).isEqualTo(302);
        assertThat(hops.get(0).location()).isEqualTo(LOGIN_URL);
        assertThat(hops.get(1).status()).isEqualTo(302);
        assertThat(hops.get(1).location()).startsWith(MOCK.authorizationEndpointUrl(REG).toString());
    }

    @Test
    void loginPathIsNotServedButRedirectsToTheRegistration() throws Exception {
        Hop login = new SsoBrowser(origin()).open("/login").get(0);

        assertThat(login.status()).isEqualTo(302);
        assertThat(login.location()).isEqualTo(LOGIN_URL);
    }

    @Test
    void unauthenticatedHtmxRequestGets401WithHxRedirect() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(origin() + "/probe/whoami")).header("HX-Request", "true").build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("HX-Redirect")).hasValue(LOGIN_URL);
    }

    // --- roles from rules

    @Test
    void verifiedEmailInTheDomainGetsUser() throws Exception {
        Hop whoami = signIn(new SsoBrowser(origin()), "/probe/whoami", "ann", verifiedEmail("ann@example.com"));

        assertThat(whoami.uri().getPath()).isEqualTo("/probe/whoami");
        assertThat(whoami.status()).isEqualTo(200);
        assertThat(whoami.body()).contains("ROLE_USER").doesNotContain("ROLE_ADMIN");
    }

    @Test
    void memberOfZicoAdminsGetsAdmin() throws Exception {
        Hop whoami = signIn(new SsoBrowser(origin()), "/probe/whoami", "bea",
                Map.of("preferred_username", "bea", "groups", List.of("zico-admins")));

        assertThat(whoami.status()).isEqualTo(200);
        assertThat(whoami.body()).contains("ROLE_ADMIN");
    }

    @Test
    void unverifiedEmailMatchesNoRule() throws Exception {
        Hop whoami = signIn(new SsoBrowser(origin()), "/probe/whoami", "cid",
                Map.of("email", "cid@example.com", "email_verified", false));

        assertThat(whoami.status()).isEqualTo(403);
    }

    // --- users without a role

    static final Map<String, Object> NO_RULE_USER =
            Map.of("preferred_username", "dan", "email", "dan@elsewhere.org", "email_verified", true);

    @Test
    void userMatchingNoRuleGetsTheNoAccessPageWithSignOut() throws Exception {
        Hop page = signIn(new SsoBrowser(origin()), "/", "dan", NO_RULE_USER);

        assertThat(page.uri().getPath()).isEqualTo("/");
        assertThat(page.status()).isEqualTo(403);
        assertThat(page.response().headers().firstValue("Content-Type").orElse("")).startsWith("text/html");
        assertThat(page.body())
                .contains("no access to zico")
                .contains("dan")
                .containsPattern("<form method=\"post\" action=\"/logout\">")
                .containsPattern("name=\"_csrf\"\\s+value=\"[^\"]+\"");
    }

    @Test
    void noAccessPageWithoutASignedInUserLinksToSignIn() throws Exception {
        Hop page = new SsoBrowser(origin()).open("/no-access").get(0);

        assertThat(page.status()).isEqualTo(403);
        assertThat(page.body()).contains("no access to zico").contains("href=\"/\"").doesNotContain("/logout");
    }

    @Nested
    @TestPropertySource(properties = "zico.security.oauth2.default-role=USER")
    class WithDefaultRoleUser {

        @Value("${local.server.port}")
        int nestedPort;

        @Test
        void userMatchingNoRuleGetsIn() throws Exception {
            nextUser("dan", NO_RULE_USER);
            Hop page = new SsoBrowser("http://localhost:" + nestedPort).land("/");

            assertThat(page.uri().getPath()).isEqualTo("/");
            assertThat(page.status()).isEqualTo(200);
        }
    }

    // --- logout

    @Test
    void logoutEndsTheSessionAtTheProvider() throws Exception {
        SsoBrowser browser = new SsoBrowser(origin());
        Hop home = signIn(browser, "/", "ann", verifiedEmail("ann@example.com"));
        assertThat(home.status()).isEqualTo(200);

        HttpResponse<String> logout = browser.ui().postForm("/logout", Map.of("_csrf", SsoBrowser.csrfMeta(home.body())));

        assertThat(logout.statusCode()).isEqualTo(302);
        URI location = URI.create(logout.headers().firstValue("Location").orElseThrow());
        assertThat(location.toString()).startsWith(MOCK.endSessionEndpointUrl(REG).toString());
        assertThat(location.getQuery()).contains("id_token_hint=");
        assertThat(location.getQuery()).containsPattern("post_logout_redirect_uri=[^&]*/signed-out(&|$)");

        Hop again = browser.open("/").get(0);
        assertThat(again.status()).isEqualTo(302);
        assertThat(again.location()).isEqualTo(LOGIN_URL);
    }

    @Test
    void signedOutPageOffersSignInWithoutAutomaticRedirect() throws Exception {
        Hop page = new SsoBrowser(origin()).open("/signed-out").get(0);

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.main()).contains("Signed out").contains("href=\"/\"")
                .doesNotContain("<script").doesNotContainIgnoringCase("http-equiv");
        assertThat(page.body()).doesNotContainIgnoringCase("http-equiv=\"refresh\"");
    }

    @Test
    void signedOutPageWithErrorSaysSignInFailed() throws Exception {
        Hop page = new SsoBrowser(origin()).open("/signed-out?error").get(0);

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body()).contains("Sign-in failed").contains("href=\"/\"");
    }

    @Test
    void rejectedCallbackEndsOnTheSignedOutPageInsteadOfLoopingBackIntoSignIn() throws Exception {
        SsoBrowser browser = new SsoBrowser(origin());

        List<Hop> hops = browser.open("/login/oauth2/code/" + REG + "?code=x&state=bogus");

        assertThat(hops.get(0).status()).isEqualTo(302);
        assertThat(hops.get(0).location()).isEqualTo("/signed-out?error");
        Hop page = hops.get(hops.size() - 1);
        assertThat(hops).hasSize(2);
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body()).contains("Sign-in failed").contains("href=\"/\"");
    }

    // --- a strict policy, and the mark of the console

    @Test
    void ssoPagesHaveNothingInlineAndNoMarkOfTheConsole() throws Exception {
        SsoBrowser anonymous = new SsoBrowser(origin());
        Hop signedInWithoutARole = signIn(new SsoBrowser(origin()), "/", "dan", NO_RULE_USER);

        for (Hop page : List.of(anonymous.open("/signed-out").get(0), anonymous.open("/signed-out?error").get(0),
                anonymous.open("/no-access").get(0), signedInWithoutARole)) {
            assertThat(InlineCode.in(Jsoup.parse(page.body()))).as(page.uri().toString()).isEmpty();
            // the mark of the console's answers, by which js/zico.js knows them from a login page
            assertThat(page.response().headers().firstValue("X-Zico")).as(page.uri().toString()).isEmpty();
        }
    }

    // --- everything from the jar

    @Test
    void ssoPagesAndTheirAssetsReferenceNothingOutsideTheJar() throws Exception {
        SsoBrowser anonymous = new SsoBrowser(origin());
        ExternalUrls.Crawl crawl = new ExternalUrls.Crawl(origin(), anonymous.ui()::get);
        Hop signedOut = anonymous.open("/signed-out").get(0);
        assertThat(signedOut.status()).isEqualTo(200);
        crawl.page(signedOut.uri(), signedOut.response());

        Hop noAccess = signIn(new SsoBrowser(origin()), "/", "dan", NO_RULE_USER);
        assertThat(noAccess.status()).isEqualTo(403);
        crawl.page(noAccess.uri(), noAccess.response());

        assertThat(crawl.findings()).as("external URLs").isEmpty();
    }

    // --- the other chains are untouched

    @Test
    void apiTakesBasicForLocalUsersButNotTheSsoSession() throws Exception {
        SsoBrowser browser = new SsoBrowser(origin());
        assertThat(signIn(browser, "/probe/whoami", "ann", verifiedEmail("ann@example.com")).status())
                .isEqualTo(200);

        String basic = Base64.getEncoder().encodeToString(
                (TestUsers.ALICE + ":" + TestUsers.ALICE_PASSWORD).getBytes(StandardCharsets.UTF_8));
        HttpResponse<String> withBasic = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(origin() + "/api/probe"))
                        .header("Authorization", "Basic " + basic).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(withBasic.statusCode()).isEqualTo(200);
        assertThat(withBasic.body()).contains("\"name\":\"alice\"");
        assertThat(browser.ui().get("/api/probe").statusCode()).isEqualTo(401);
    }

    @Test
    void agentEndpointsNeedNoCredentials() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(origin() + "/agent/submit/probe"))
                        .POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(202);
    }
}
