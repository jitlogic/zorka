package com.jitlogic.zico.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.app.security.UiSession;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.console.DemoData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Everything the UI serves must come from the jar: no CDN, no web fonts, no remote scripts. Fetches each page
 * and every same-origin script, stylesheet and image it references (and what those stylesheets reference) and
 * fails on any {@code http(s)://} string that is not our own origin or allowlisted. Runs in Local Mode: the login
 * page is fetched unauthenticated, then the test signs in through the form and fetches the rest with the session.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "zico.store.memory.max-size=66MB")
@Import(DemoDataConfig.class)
class NoExternalUrlsTest {

    /** Pages to check. UI Sub-issues append theirs. Pages in {@link #PUBLIC_PAGES} come first. */
    static final List<String> PAGES = List.of("/login", "/", "/?err=1&min=500ms&a.component=db", "/ui/spans",
            detail(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN, "span"),
            detail(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN, "tree"),
            detail(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN, "stats"),
            detail(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN, "trace"),
            detail(DemoData.ERROR_TRACE, DemoData.ERROR_SPAN, "span"));

    private static String detail(String trace, long span, String tab) {
        return "/ui/detail/" + trace + "/" + Span.hex(span) + "?tab=" + tab;
    }

    /** Assets the console page links, which the crawl must reach through the page's own links. */
    static final List<String> CONSOLE_ASSETS = List.of("/css/zico.css", "/js/theme.js", "/js/zico.js", "/js/csrf.js");

    /** Pages fetched before signing in. */
    static final Set<String> PUBLIC_PAGES = Set.of("/login");

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    @Value("${local.server.port}")
    int port;

    @Test
    void pagesAndTheirAssetsReferenceNothingOutsideTheJar() throws Exception {
        String origin = "http://localhost:" + port;
        UiSession ui = new UiSession(origin);
        ExternalUrls.Crawl crawl = new ExternalUrls.Crawl(origin, ui::get);
        boolean signedIn = false;
        for (String page : PAGES) {
            if (!signedIn && !PUBLIC_PAGES.contains(page)) {
                ui.signIn(TestUsers.ALICE, TestUsers.ALICE_PASSWORD);
                signedIn = true;
            }
            URI uri = URI.create(origin + page);
            HttpResponse<String> response = ui.get(uri);
            assertThat(response.statusCode()).as("GET %s", page).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type").orElse(""))
                    .as("Content-Type of %s", page).startsWith("text/html");
            crawl.page(uri, response);
        }

        assertThat(crawl.findings()).as("external URLs").isEmpty();
        assertThat(crawl.visited()).extracting(URI::getPath).contains(CONSOLE_ASSETS.toArray(String[]::new));
    }
}
