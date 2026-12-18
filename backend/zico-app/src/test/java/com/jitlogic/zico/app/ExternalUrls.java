package com.jitlogic.zico.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Regex scanning of our own pages and stylesheets for anything that would load or name a resource
 * from outside the jar. No HTML parser on purpose: the pages are our own templates.
 */
public final class ExternalUrls {

    private static final Pattern URL = Pattern.compile("https?://[^\\s\"'<>()\\\\`,;{}\\[\\]]+");
    private static final Pattern TAG = Pattern.compile("<(script|link|img)\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("\\b(?:src|href)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CSS_URL = Pattern.compile("url\\(\\s*(?:\"([^\"]*)\"|'([^']*)'|([^)\\s]*))\\s*\\)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CSS_IMPORT = Pattern.compile("@import\\s+(?:\"([^\"]*)\"|'([^']*)')",
            Pattern.CASE_INSENSITIVE);

    /** Exact strings that are never fetched, each with the reason it is harmless. */
    public static final Set<String> ALLOWED = Set.of(
            // SVG namespace identifier in inline icons; an XML name, not a resource reference.
            "http://www.w3.org/2000/svg",
            // XLink namespace identifier in inline icons; an XML name, not a resource reference.
            "http://www.w3.org/1999/xlink");

    private ExternalUrls() {}

    /** How a {@link Crawl} fetches assets, e.g. {@code UiSession::get}. */
    @FunctionalInterface
    public interface Fetcher {
        HttpResponse<String> get(URI uri) throws Exception;
    }

    /**
     * Scans pages and, transitively, every same-origin script, stylesheet and image they load (and what those
     * stylesheets reference) for {@code http(s)://} strings outside the own origin and the allowlist. Each URI is
     * fetched once per crawl; assets must answer 200, the status of the pages themselves is left to the caller.
     */
    public static final class Crawl {

        private final String origin;
        private final Set<String> allowlist;
        private final Fetcher fetcher;
        private final List<String> findings = new ArrayList<>();
        private final Set<URI> seen = new HashSet<>();

        /** A crawl allowing only {@link #ALLOWED}. @param origin own origin, e.g. {@code http://localhost:8640} */
        public Crawl(String origin, Fetcher fetcher) {
            this(origin, ALLOWED, fetcher);
        }

        /** @param origin own origin, e.g. {@code http://localhost:8640} */
        public Crawl(String origin, Set<String> allowlist, Fetcher fetcher) {
            this.origin = origin;
            this.allowlist = allowlist;
            this.fetcher = fetcher;
        }

        /** Scans {@code response}, the already fetched page {@code uri}, and the assets it loads. */
        public void page(URI uri, HttpResponse<String> response) throws Exception {
            seen.add(uri);
            Deque<URI> queue = new ArrayDeque<>();
            scan(uri, response, queue);
            while (!queue.isEmpty()) {
                URI asset = queue.poll();
                HttpResponse<String> assetResponse = fetcher.get(asset);
                assertThat(assetResponse.statusCode()).as("GET %s", asset).isEqualTo(200);
                scan(asset, assetResponse, queue);
            }
        }

        /** Every URI scanned so far: the pages given to {@link #page} and the assets fetched for them. */
        public Set<URI> visited() {
            return Set.copyOf(seen);
        }

        /** What was found so far: {@code "<path> mentions <url>"}, in order. */
        public List<String> findings() {
            return List.copyOf(findings);
        }

        private void scan(URI uri, HttpResponse<String> response, Deque<URI> queue) {
            String body = response.body();
            for (String url : external(body, origin, allowlist)) {
                findings.add(uri.getPath() + " mentions " + url);
            }
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            List<String> links = new ArrayList<>();
            if (contentType.startsWith("text/html")) {
                links.addAll(assetLinks(body));
            } else if (contentType.startsWith("text/css")) {
                links.addAll(cssLinks(body));
            }
            for (String link : links) {
                if (isProtocolRelative(link)) {
                    findings.add(uri.getPath() + " mentions " + link);
                    continue;
                }
                URI target = uri.resolve(link);
                if (seen.add(target)) {
                    queue.add(target);
                }
            }
        }
    }

    /**
     * {@code src}/{@code href} targets of {@code <script>}, {@code <link>} and {@code <img>}, in order, except
     * those with a scheme ({@code http:}, {@code data:}, ...). Protocol-relative targets ({@code //host/x}) are
     * kept: the caller must report them (see {@link #isProtocolRelative}), not fetch them.
     */
    static List<String> assetLinks(String html) {
        List<String> links = new ArrayList<>();
        Matcher tags = TAG.matcher(html);
        while (tags.find()) {
            Matcher attr = ATTR.matcher(tags.group());
            while (attr.find()) {
                addUnlessSchemed(links, attr.group(1) != null ? attr.group(1) : attr.group(2));
            }
        }
        return links;
    }

    /**
     * {@code @import} targets, then {@code url(...)} targets, of a stylesheet, in order of appearance, with the same
     * exceptions and the same protocol-relative rule as {@link #assetLinks}.
     */
    static List<String> cssLinks(String css) {
        List<String> links = new ArrayList<>();
        Matcher imports = CSS_IMPORT.matcher(css);
        while (imports.find()) {
            addUnlessSchemed(links, imports.group(1) != null ? imports.group(1) : imports.group(2));
        }
        Matcher urls = CSS_URL.matcher(css);
        while (urls.find()) {
            addUnlessSchemed(links, urls.group(1) != null ? urls.group(1)
                    : urls.group(2) != null ? urls.group(2) : urls.group(3));
        }
        return links;
    }

    /** Whether a link from {@link #assetLinks} or {@link #cssLinks} names another host without a scheme. */
    static boolean isProtocolRelative(String link) {
        return link.startsWith("//");
    }

    /**
     * Every {@code http(s)://} occurrence in {@code body} that is neither on {@code ownOrigin} nor exactly an
     * allowlisted string, once each, in order of appearance.
     */
    static List<String> external(String body, String ownOrigin, Set<String> allowlist) {
        Set<String> offending = new LinkedHashSet<>();
        Matcher m = URL.matcher(body);
        while (m.find()) {
            String url = m.group();
            if (!allowlist.contains(url) && !isOwn(url, ownOrigin)) {
                offending.add(url);
            }
        }
        return new ArrayList<>(offending);
    }

    private static boolean isOwn(String url, String ownOrigin) {
        if (!url.startsWith(ownOrigin)) {
            return false;
        }
        return url.length() == ownOrigin.length() || "/?#".indexOf(url.charAt(ownOrigin.length())) >= 0;
    }

    private static void addUnlessSchemed(List<String> links, String target) {
        if (target == null || target.isBlank()) {
            return;
        }
        String t = target.trim();
        if (!t.matches("(?i)^[a-z][a-z0-9+.-]*:.*")) {
            links.add(t);
        }
    }
}
