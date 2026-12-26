package com.jitlogic.zico.app.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jitlogic.zico.console.InlineCode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Local Mode: the three filter chains with local users. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(SecurityProbeController.class)
class LocalModeSecurityTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Value("${local.server.port}")
    int port;

    // --- /api/** : HTTP Basic

    @Test
    void apiAcceptsBasicForAUser() throws Exception {
        mvc.perform(get("/api/probe").with(httpBasic(TestUsers.ALICE, TestUsers.ALICE_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(TestUsers.ALICE));
    }

    @Test
    void apiWithoutCredentialsIs401WithBasicChallengeAndNoRedirect() throws Exception {
        mvc.perform(get("/api/probe"))
                .andExpect(status().isUnauthorized())
                // Spring Security 7 appends the RFC 7617 charset parameter: Basic realm="zico", charset="UTF-8"
                .andExpect(header().string("WWW-Authenticate", startsWith("Basic realm=\"zico\"")))
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void apiWithWrongPasswordIs401() throws Exception {
        mvc.perform(get("/api/probe").with(httpBasic(TestUsers.ALICE, "wrong")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiAdminIsForbiddenForAUserAndOpenForAnAdmin() throws Exception {
        mvc.perform(get("/api/admin/probe").with(httpBasic(TestUsers.ALICE, TestUsers.ALICE_PASSWORD)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/probe").with(httpBasic(TestUsers.BOB, TestUsers.BOB_PASSWORD)))
                .andExpect(status().isOk());
    }

    @Test
    void adminImpliesUserOnTheApi() throws Exception {
        mvc.perform(get("/api/probe").with(httpBasic(TestUsers.BOB, TestUsers.BOB_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(TestUsers.BOB));
    }

    @Test
    void apiResponsesNeverSetASessionCookie() throws Exception {
        assertNoSessionCookie(http("/api/probe", basic(TestUsers.ALICE, TestUsers.ALICE_PASSWORD)), 200);
        assertNoSessionCookie(http("/api/probe", null), 401);
        assertNoSessionCookie(http("/api/admin/probe", basic(TestUsers.ALICE, TestUsers.ALICE_PASSWORD)), 403);
    }

    // --- /agent/** : open

    @Test
    void agentAcceptsPostsWithoutCredentialsOrCsrfToken() throws Exception {
        mvc.perform(post("/agent/submit/probe")).andExpect(status().isAccepted());
    }

    // --- UI chain: Local Mode login

    @Test
    void loginPageIsAFormWithCsrfField() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("<form method=\"post\" action=\"/login\">")))
                .andExpect(content().string(containsString("name=\"username\"")))
                .andExpect(content().string(containsString("name=\"password\"")))
                .andExpect(content().string(matchesPattern("(?s).*name=\"_csrf\"\\s+value=\"[^\"]+\".*")));
    }

    @Test
    void loginPageShowsErrorAndLogoutMessages() throws Exception {
        mvc.perform(get("/login?error"))
                .andExpect(content().string(containsString("Invalid username or password")));
        mvc.perform(get("/login?logout"))
                .andExpect(content().string(containsString("Signed out")));
        mvc.perform(get("/login"))
                .andExpect(content().string(not(containsString("Invalid username or password"))));
    }

    @Test
    void formLoginStartsASessionThatReachesTheUi() throws Exception {
        MvcResult login = mvc.perform(formLogin().user(TestUsers.ALICE).password(TestUsers.ALICE_PASSWORD))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);

        mvc.perform(get("/probe/whoami").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(TestUsers.ALICE))
                .andExpect(jsonPath("$.authorities", hasItem("ROLE_USER")));
    }

    @Test
    void wrongPasswordReturnsToTheLoginPageWithError() throws Exception {
        mvc.perform(formLogin().user(TestUsers.ALICE).password("wrong"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void afterLoginAnHtmxRequestIsNotWhereTheUserLands() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/probe/whoami").header("HX-Request", "true").session(session))
                .andExpect(status().isUnauthorized());

        mvc.perform(loginAsAlice().session(session))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void afterLoginAFullPageRequestIsWhereTheUserLands() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/probe/whoami").session(session)).andExpect(redirectedUrl("/login"));

        mvc.perform(loginAsAlice().session(session))
                .andExpect(header().string("Location", endsWith("/probe/whoami?continue")));
    }

    @Test
    void afterLoginABackgroundBrowserRequestIsNotWhereTheUserLands() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/probe/whoami").session(session)).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/.well-known/appspecific/com.chrome.devtools.json").session(session))
                .andExpect(redirectedUrl("/login"));

        mvc.perform(loginAsAlice().session(session))
                .andExpect(header().string("Location", endsWith("/probe/whoami?continue")));
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc
                .perform(formLogin().user(TestUsers.ALICE).password(TestUsers.ALICE_PASSWORD))
                .andReturn().getRequest().getSession(false);

        mvc.perform(post("/logout").with(csrf()).session(session)).andExpect(redirectedUrl("/login?logout"));
        mvc.perform(get("/probe/whoami").session(session)).andExpect(redirectedUrl("/login"));
    }

    @Test
    void loginOverRealHttpReachesTheUi() throws Exception {
        UiSession ui = UiSession.login("http://localhost:" + port, TestUsers.BOB, TestUsers.BOB_PASSWORD);

        HttpResponse<String> whoami = ui.get("/probe/whoami");
        assertThat(whoami.statusCode()).isEqualTo(200);
        assertThat(whoami.body()).contains("\"name\":\"bob\"");
        assertThat(new UiSession("http://localhost:" + port).get("/login?error").body())
                .contains("Invalid username or password");
    }

    // --- UI chain: CSRF for htmx

    @Test
    void pagesCarryTheCsrfTokenInMetaTagsAndItWorksAsAHeader() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc.perform(loginAsAlice()).andReturn().getRequest()
                .getSession(false);
        String page = mvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<meta name=\"_csrf_header\" content=\"X-CSRF-TOKEN\">")))
                .andReturn().getResponse().getContentAsString();
        Matcher meta = Pattern.compile("<meta name=\"_csrf\" content=\"([^\"]+)\">").matcher(page);
        assertThat(meta.find()).as("<meta name=\"_csrf\"> in %s", page).isTrue();

        mvc.perform(post("/probe/whoami").session(session).header("X-CSRF-TOKEN", meta.group(1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(TestUsers.ALICE));
        mvc.perform(post("/probe/whoami").session(session))
                .andExpect(status().isForbidden());
    }

    @Test
    void csrfMetasAndTheirScriptComeBeforeHtmxAndThePageHeadContent() throws Exception {
        String page = mvc.perform(get("/probe/page").with(user(TestUsers.ALICE).roles("USER")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        int csrf = page.indexOf("<meta name=\"_csrf\"");
        int header = page.indexOf("<meta name=\"_csrf_header\"");
        int hook = page.indexOf("<script src=\"/js/csrf.js\"></script>");
        int htmx = page.indexOf("<script src=\"/zico/js/htmx.min.js\" defer></script>");
        int head = page.indexOf(SecurityProbeController.PAGE_HEAD);
        assertThat(csrf).as("_csrf meta in %s", page).isGreaterThan(page.indexOf("<head>"));
        assertThat(header).as("_csrf_header meta in %s", page).isGreaterThan(csrf);
        assertThat(hook).as("htmx hook in %s", page).isGreaterThan(header);
        assertThat(htmx).as("htmx in %s", page).isGreaterThan(hook);
        assertThat(head).as("page head content in %s", page).isGreaterThan(hook).isLessThan(page.indexOf("</head>"));
    }

    @Test
    void theHtmxHookIsOpenBeforeALogin() throws Exception {
        mvc.perform(get("/js/csrf.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/javascript"))
                .andExpect(content().string(containsString("htmx:config:request")));
    }

    @Test
    void theLoginPageHasNoInlineStyleOrScript() throws Exception {
        for (String uri : List.of("/login", "/login?error", "/login?logout")) {
            String page = mvc.perform(get(uri)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertThat(InlineCode.in(Jsoup.parse(page))).as(uri).isEmpty();
        }
    }

    /** By this js/zico.js tells a login page, which htmx got instead of a fragment, from an answer of the console. */
    @Test
    void theLoginPageDoesNotCarryTheMarkOfTheConsole() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isOk()).andExpect(header().doesNotExist("X-Zico"));
        mvc.perform(get("/").header("HX-Request", "true")).andExpect(header().doesNotExist("X-Zico"));
    }

    // --- UI chain

    @Test
    void unauthenticatedBrowserRequestRedirectsToLogin() throws Exception {
        mvc.perform(get("/")).andExpect(status().isFound()).andExpect(redirectedUrl("/login"));
    }

    @Test
    void unauthenticatedHtmxRequestGets401WithHxRedirectAndNoLocation() throws Exception {
        mvc.perform(get("/").header("HX-Request", "true"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("HX-Redirect", "/login"))
                .andExpect(header().doesNotExist("Location"));
    }

    @Test
    void healthAndPrometheusAreOpen() throws Exception {
        assertThat(http("/actuator/health", null).statusCode()).isEqualTo(200);
        assertThat(http("/actuator/prometheus", null).statusCode()).isEqualTo(200);
    }

    @Test
    void otherActuatorEndpointsNeedAdmin() throws Exception {
        mvc.perform(get("/actuator").with(user(TestUsers.ALICE).roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/actuator").with(user(TestUsers.BOB).roles("ADMIN")))
                .andExpect(status().isOk());
    }

    private static MockHttpServletRequestBuilder loginAsAlice() {
        return post("/login").param("username", TestUsers.ALICE).param("password", TestUsers.ALICE_PASSWORD)
                .with(csrf());
    }

    private HttpResponse<String> http(String path, String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private static void assertNoSessionCookie(HttpResponse<String> response, int expectedStatus) {
        assertThat(response.statusCode()).isEqualTo(expectedStatus);
        assertThat(response.headers().allValues("Set-Cookie")).as("Set-Cookie").isEmpty();
    }
}
