package com.jitlogic.zico.app.security.sso;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.app.security.UiSession;
import java.net.URI;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A browser for SSO flows over real HTTP: a {@link UiSession} (cookies, no automatic redirects) that follows
 * redirect chains hop by hop across zico and the identity provider, so tests can assert on every hop.
 */
final class SsoBrowser {

    private static final int MAX_HOPS = 10;

    /** One request of a redirect chain and its response. */
    record Hop(URI uri, HttpResponse<String> response) {

        int status() {
            return response.statusCode();
        }

        /** The {@code Location} header, or {@code ""}. */
        String location() {
            return response.headers().firstValue("Location").orElse("");
        }

        String body() {
            return response.body();
        }

        /** The page's own content, the {@code <main>} element of the layout, without the layout's head scripts. */
        String main() {
            String html = response.body();
            int start = html.indexOf("<main");
            int end = html.indexOf("</main>");
            assertThat(start).as("<main> in page").isGreaterThanOrEqualTo(0);
            return html.substring(start, end + "</main>".length());
        }
    }

    private static final Pattern CSRF_META = Pattern.compile("<meta name=\"_csrf\" content=\"([^\"]+)\">");

    /** The CSRF token of the page's {@code _csrf} meta element, which is what htmx sends and what a test posts. */
    static String csrfMeta(String html) {
        Matcher m = CSRF_META.matcher(html);
        assertThat(m.find()).as("_csrf meta in page").isTrue();
        return m.group(1);
    }

    private final String origin;
    private final UiSession ui;

    SsoBrowser(String origin) {
        this.origin = origin;
        this.ui = new UiSession(origin);
    }

    UiSession ui() {
        return ui;
    }

    /** GETs {@code path} on zico and follows redirects; returns every hop, the last one not a redirect. */
    List<Hop> open(String path) throws Exception {
        URI uri = URI.create(origin + path);
        return follow(new Hop(uri, ui.get(uri)));
    }

    /** Follows the redirects starting at {@code first}; returns {@code first} and every following hop. */
    List<Hop> follow(Hop first) throws Exception {
        List<Hop> hops = new ArrayList<>(List.of(first));
        Hop hop = first;
        while (hop.status() / 100 == 3) {
            if (hops.size() > MAX_HOPS) {
                throw new IllegalStateException("more than " + MAX_HOPS + " redirects: " + hops);
            }
            URI next = hop.uri().resolve(hop.location());
            hop = new Hop(next, ui.get(next));
            hops.add(hop);
        }
        return hops;
    }

    /** The last hop of {@link #open}. */
    Hop land(String path) throws Exception {
        List<Hop> hops = open(path);
        return hops.get(hops.size() - 1);
    }
}
