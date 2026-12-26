package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link Console} over a memory Store with {@link DemoData}: requests in, responses out. */
class ConsoleTest {

    private static final String HTMX = "/zico/js/htmx.min.js";
    private static final String TREE = "ui/detail/" + DemoData.TREE_TRACE + "/" + Span.hex(DemoData.TREE_SPAN);
    private static final String HTML = "text/html;charset=UTF-8";
    private static final String TEXT = "text/plain;charset=UTF-8";
    private static final List<String> FILES = List.of("css/zico.css", "js/zico.js", "js/theme.js", "js/htmx.min.js");

    private static final TraceStore STORE = new MemoryStore(new MemoryStoreConfig(64L << 20));

    private final Console console = new Console(STORE,
            Clock.fixed(DemoData.SPECIALS.plusSeconds(60), ZoneOffset.UTC), new UiSettings(null, null, null), "/",
            HTMX);

    @BeforeAll
    static void loadDemoData() {
        DemoData.load(new AgentSessions(STORE, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC()));
    }

    private ConsoleResponse handle(String method, String path, String query, ConsoleRequest.Page page) {
        return console.handle(new ConsoleRequest(method, path, QueryStrings.decode(query), null, page));
    }

    private ConsoleResponse get(String path, String query) {
        return handle("GET", path, query, null);
    }

    private static String body(ConsoleResponse response) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            response.writeTo(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private ConsoleResponse getIfNoneMatch(String method, String path, String ifNoneMatch) {
        return console.handle(new ConsoleRequest(method, path, Map.of(), ifNoneMatch, null));
    }

    /** The headers of everything but a static file, with {@code more} names and values. */
    static Map<String, String> pageHeaders(String type, String... more) {
        Map<String, String> headers = new HashMap<>(Map.of(
                "Content-Type", type,
                "Cache-Control", "no-store",
                "X-Content-Type-Options", "nosniff",
                "X-Frame-Options", "DENY",
                "Content-Security-Policy", "default-src 'self'; object-src 'none'; base-uri 'none'; "
                        + "form-action 'self'; frame-ancestors 'none'",
                "X-Zico", "1"));
        for (int i = 0; i < more.length; i += 2) {
            headers.put(more[i], more[i + 1]);
        }
        return headers;
    }

    private String page(ConsoleRequest.Page page) {
        return body(handle("GET", "", "", page));
    }

    /** {@code <time>} elements: one per Span row. */
    private static int rows(String html) {
        return html.split("<time ", -1).length - 1;
    }

    // --- paths and methods

    /** Every path: its path below the mount, its query, the label and the content type, and a piece of the body. */
    @ParameterizedTest(name = "{0}?{1}")
    @CsvSource(delimiter = '|', value = {
        "''           | ''        | ui-page  | text/html;charset=UTF-8       | <title>Traces · zico</title>",
        "ui/spans     | ''        | ui-rows  | text/html;charset=UTF-8       | <tr data-sel=",
        "TREE         | ''        | ui-span  | text/html;charset=UTF-8       | aria-selected=\"true\"",
        "TREE         | tab=tree  | ui-tree  | text/html;charset=UTF-8       | data-tree",
        "TREE         | tab=stats | ui-stats | text/html;charset=UTF-8       | <table class=\"t stats\">",
        "TREE         | tab=trace | ui-trace | text/html;charset=UTF-8       | class=\"trace-rows\"",
        "TREE         | tab=bogus | ui-span  | text/html;charset=UTF-8       | class=\"attrs ids\"",
        "css/zico.css | ''        | static   | text/css;charset=UTF-8        | #console {",
        "js/zico.js   | ''        | static   | text/javascript;charset=UTF-8 | htmx",
        "js/theme.js  | ''        | static   | text/javascript;charset=UTF-8 | theme",
        "js/htmx.min.js | ''      | static   | text/javascript;charset=UTF-8 | htmx"})
    void getAndHeadAnswerEveryPath(String path, String query, String action, String type, String piece) {
        String resolved = path.replace("TREE", TREE);
        for (String method : List.of("GET", "HEAD")) {
            ConsoleResponse response = handle(method, resolved, query, null);

            assertThat(response.status()).as(method).isEqualTo(200);
            assertThat(response.action()).as(method).isEqualTo(action);
            assertThat(response.headers()).as(method).containsEntry("Content-Type", type).containsEntry("X-Zico", "1");
            if (!action.equals("static")) {
                assertThat(response.headers()).as(method).isEqualTo(pageHeaders(type));
            }
        }
        assertThat(body(get(resolved, query))).contains(piece);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ui/spans", "TREE", "css/zico.css", "js/zico.js", "js/theme.js", "js/htmx.min.js"})
    void anotherMethodIsNotAllowed(String path) {
        for (String method : List.of("POST", "PUT", "DELETE", "OPTIONS", "get")) {
            ConsoleResponse response = handle(method, path.replace("TREE", TREE), "", null);

            assertThat(response.status()).as(method).isEqualTo(405);
            assertThat(response.action()).as(method).isEqualTo("none");
            assertThat(response.headers()).as(method).isEqualTo(pageHeaders(TEXT, "Allow", "GET, HEAD"));
            assertThat(body(response)).as(method).isEqualTo("Method not allowed");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"nope", "/", "ui", "ui/", "ui/spans/", "/ui/spans", "ui/detail", "ui/detail/a",
        "ui/detail/a/", "ui/detail//b", "ui/detail/a/b/c", "ui/detail/a/b/", "css", "css/", "css/other.css", "zico.css",
        "js/", "js/csrf.js", "js/htmx.min.js.map", "js/../x", "js/../js/zico.js", "css/../css/zico.css",
        "api", "tpl/layout.jte", "static/css/zico.css"})
    void anUnknownPathIsNotFoundWhateverTheMethod(String path) {
        for (String method : List.of("GET", "HEAD", "POST")) {
            ConsoleResponse response = handle(method, path, "", null);

            assertThat(response.status()).as(method).isEqualTo(404);
            assertThat(response.action()).as(method).isEqualTo("none");
            assertThat(response.headers()).as(method).isEqualTo(pageHeaders(TEXT));
            assertThat(body(response)).as(method).isEqualTo("Not found");
        }
    }

    @Test
    void theStaticFilesAreTheBytesOfTheirResources() throws IOException {
        for (String file : FILES) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            get(file, "").writeTo(out);

            try (InputStream in = ConsoleTest.class.getResourceAsStream("static/" + file)) {
                assertThat(out.toByteArray()).as(file).isEqualTo(in.readAllBytes());
            }
        }
    }

    // --- headers of the static files

    @Test
    void aStaticFileIsCheckedAgainWithAStrongTagOfItsOwn() {
        Set<String> tags = new HashSet<>();
        for (String file : FILES) {
            Map<String, String> headers = get(file, "").headers();
            String tag = headers.get("ETag");

            assertThat(tag).as(file).matches("\"[^\"]+\"").isEqualTo(get(file, "").headers().get("ETag"));
            assertThat(headers).as(file).isEqualTo(Map.of("Content-Type", headers.get("Content-Type"),
                    "Cache-Control", "no-cache", "ETag", tag, "X-Content-Type-Options", "nosniff", "X-Zico", "1"));
            assertThat(tags.add(tag)).as(file).isTrue();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"TAG", "W/TAG", "*", "\"other\", TAG", "\"other\",W/TAG , \"third\""})
    void aFileTheBrowserHasIsNotSentAgain(String ifNoneMatch) {
        for (String file : FILES) {
            for (String method : List.of("GET", "HEAD")) {
                String tag = get(file, "").headers().get("ETag");

                ConsoleResponse response = getIfNoneMatch(method, file, ifNoneMatch.replace("TAG", tag));

                assertThat(response.status()).as(file).isEqualTo(304);
                assertThat(response.action()).as(file).isEqualTo("static");
                assertThat(response.headers()).as(file).isEqualTo(Map.of("Cache-Control", "no-cache", "ETag", tag,
                        "X-Content-Type-Options", "nosniff", "X-Zico", "1"));
                assertThat(body(response)).as(file).isEmpty();
            }
        }
    }

    @Test
    void anotherTagGetsTheFile() {
        String tagOfAnotherFile = get("js/zico.js", "").headers().get("ETag");

        for (String ifNoneMatch : List.of("\"other\"", "", tagOfAnotherFile, "W/\"other\", \"third\"")) {
            ConsoleResponse response = getIfNoneMatch("GET", "css/zico.css", ifNoneMatch);

            assertThat(response.status()).as(ifNoneMatch).isEqualTo(200);
            assertThat(body(response)).as(ifNoneMatch).contains("#console {");
        }
    }

    @Test
    void ifNoneMatchDoesNotCountForPagesUnknownPathsAndOtherMethods() {
        assertThat(getIfNoneMatch("GET", "", "*").status()).isEqualTo(200);
        assertThat(getIfNoneMatch("GET", "ui/spans", "*").status()).isEqualTo(200);
        assertThat(getIfNoneMatch("GET", "nope", "*").status()).isEqualTo(404);
        assertThat(getIfNoneMatch("POST", "css/zico.css", "*").status()).isEqualTo(405);
    }

    /** For pages that are not made by {@link Console#handle}. */
    @Test
    void thePageHeadersAreOfferedWithoutAContentType() {
        Map<String, String> expected = pageHeaders(HTML);
        expected.remove("Content-Type");

        assertThat(Console.PAGE_HEADERS).isEqualTo(expected);
    }

    // --- the body

    @ParameterizedTest
    @ValueSource(strings = {"", "css/zico.css", "nope"})
    void writeToFlushesAndLeavesTheStreamOpen(String path) throws IOException {
        ByteArrayOutputStream sent = new ByteArrayOutputStream();
        AtomicBoolean closed = new AtomicBoolean();
        AtomicBoolean unflushed = new AtomicBoolean();
        OutputStream out = new FilterOutputStream(sent) {
            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                unflushed.set(true);
                super.write(b, off, len);
            }

            @Override
            public void flush() throws IOException {
                unflushed.set(false);
                super.flush();
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };

        get(path, "").writeTo(out);

        assertThat(unflushed).isFalse();
        assertThat(closed).isFalse();
        assertThat(sent.size()).isPositive();
    }

    /**
     * A page is rendered into the stream as it goes, so a stream that breaks does so in the middle of the template once
     * the page is larger than the writer's buffer of 8 KB.
     */
    @ParameterizedTest
    @ValueSource(strings = {"", "ui/spans", "TREE", "css/zico.css", "nope"})
    void writeToThrowsTheIoExceptionOfTheStream(String path) {
        IOException gone = new IOException("client went away");
        OutputStream out = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw gone;
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw gone;
            }
        };
        ConsoleResponse response = get(path.replace("TREE", TREE), "");

        assertThatThrownBy(() -> response.writeTo(out)).isSameAs(gone);
    }

    // --- parameters

    @Test
    void awrongFilterGivesThePageWithStatus400() {
        ConsoleResponse response = get("", "min=abc&err=1");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.action()).isEqualTo("ui-page");
        assertThat(response.headers()).isEqualTo(pageHeaders(HTML));
        String html = body(response);
        assertThat(html).contains("<!DOCTYPE html>", "Invalid filter — min: ", "clear filters");
        assertThat(rows(html)).isZero();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"min=abc|min: ", "at=yesterday|at: ", "offset=-1|offset: "})
    void awrongParameterOfTheRowsGivesOneRowWithStatus400(String query, String problem) {
        ConsoleResponse response = get("ui/spans", query);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.action()).isEqualTo("ui-rows");
        assertThat(response.headers()).isEqualTo(pageHeaders(HTML));
        assertThat(body(response).strip()).startsWith("<tr class=\"notice\">").contains("Invalid filter — " + problem);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "ui/detail/xyz/1|''|ui-span|traceId: ",
        "ui/detail/0123456789abcdef/zz|tab=tree|ui-tree|spanId: ",
        "ui/detail/0123456789abcdef/1|tab=stats&min=abc|ui-stats|min: "})
    void awrongParameterOfThePaneGivesItsErrorLineWithStatus400(String path, String query, String action,
            String problem) {
        ConsoleResponse response = get(path, query);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.action()).isEqualTo(action);
        assertThat(response.headers()).isEqualTo(pageHeaders(HTML));
        assertThat(body(response)).contains("<div class=\"err detail-err\">" + problem);
    }

    @Test
    void aMissingSpanIsNoError() {
        ConsoleResponse response = get("ui/detail/" + DemoData.DIST_TRACE + "/1", "");

        assertThat(response.status()).isEqualTo(200);
        assertThat(body(response)).contains("Span 0000000000000001 not found");
    }

    @Test
    void theFirstValueCountsForTabSortAndAtAndTheLastForTheFilters() {
        assertThat(get(TREE, "tab=stats&tab=tree").action()).isEqualTo("ui-stats");
        assertThat(body(get(TREE, "tab=stats&sort=calls&sort=max")))
                .containsPattern("aria-sort=\"descending\"><a [^>]*sort=calls\"");
        assertThat(get("ui/spans", "at=2026-12-17T12:00:00Z&at=yesterday").status()).isEqualTo(200);
        assertThat(get("ui/spans", "min=abc&min=1s").status()).isEqualTo(200);
        assertThat(get("ui/spans", "min=1s&min=abc").status()).isEqualTo(400);
    }

    @Test
    void theFirstSelectionCounts() {
        String sel = DemoData.TREE_TRACE + "." + Span.hex(DemoData.TREE_SPAN);

        assertThat(body(get("", "sel=" + sel + "&sel=nothing&tab=tree&tab=stats")))
                .contains("hx-get=\"/" + TREE + "?tab=tree\" hx-trigger=\"load\"");
        assertThat(body(get("", "sel=nothing&sel=" + sel))).doesNotContain("hx-trigger=\"load\"");
    }

    @Test
    void aRelativeRangeIsResolvedByTheClockAndCarriedToTheNextRows() {
        String html = body(get("", "since=30d"));
        Matcher next = Pattern.compile("hx-get=\"(/ui/spans\\?[^\"]*)\"").matcher(html);

        assertThat(next.find()).as("next rows").isTrue();
        assertThat(next.group(1)).isEqualTo("/ui/spans?since=30d&amp;offset=50&amp;at=2026-12-17T11:01:00Z");
    }

    // --- what the application adds to a full page

    @Test
    void thePageIsOptionalAndSoIsEachOfItsParts() {
        String empty = page(new ConsoleRequest.Page(null, null, null, null));

        assertThat(page(null)).isEqualTo(empty);
        assertThat(empty).contains("<span id=\"store-status\" class=\"mu\">store: memory · ")
                .contains(DemoData.SPAN_COUNT + " spans</span>")
                .doesNotContain("sessions", "menu user", "action=\"/logout\"")
                .containsPattern("</header>\\s*<div id=\"filter-bar\"");
        assertThat(rows(empty)).isEqualTo(50);
    }

    @Test
    void aUserGetsTheUserMenuWithTheSignOutForm() {
        String html = page(new ConsoleRequest.Page(
                new ConsoleRequest.User("<ada>", "ADMIN", "_csrf", "t0ken"), null, null, null));

        assertThat(html).contains("<details class=\"menu user\">", "&lt;ada&gt;", ">ADMIN</div>",
                "<form action=\"/logout\" method=\"post\">",
                "<input type=\"hidden\" name=\"_csrf\" value=\"t0ken\">");
        assertThat(html).doesNotContain("<ada>");
    }

    @Test
    void aUserWithoutACsrfTokenSignsOutWithoutTheField() {
        String html = page(new ConsoleRequest.Page(
                new ConsoleRequest.User("ada", "USER", null, null), null, null, null));

        assertThat(html).containsPattern("<form action=\"/logout\" method=\"post\">\\s*<button");
    }

    @Test
    void theNumberOfAgentSessionsEndsTheStoreLine() {
        assertThat(page(new ConsoleRequest.Page(null, 3, null, null)))
                .contains(DemoData.SPAN_COUNT + " spans · 3 sessions</span>");
    }

    @Test
    void headHtmlIsPrintedAsItIsBeforeTheTitle() {
        String head = "<meta name=\"probe\" content=\"a&amp;b\">";

        String html = page(new ConsoleRequest.Page(null, null, head, null));

        assertThat(html).contains(head);
        assertThat(html.indexOf(head)).isLessThan(html.indexOf("<title>"));
    }

    @Test
    void theNoticeIsOneEscapedLineUnderTheHeader() {
        String html = page(new ConsoleRequest.Page(null, null, null, "Traces <off> & \"gone\""));

        assertThat(html).containsPattern(
                "</header>\\s*<div class=\"mu\">Traces &lt;off&gt; &amp; \"gone\"</div>\\s*<div id=\"filter-bar\"");
        assertThat(html).doesNotContain("<off>");
    }

    // --- layout

    @Test
    void thePageLoadsHtmxFromTheGivenUrl() {
        assertThat(page(null)).contains("<script src=\"" + HTMX + "\" defer></script>",
                "<link rel=\"stylesheet\" href=\"/css/zico.css\">", "<script src=\"/js/theme.js\"></script>",
                "<script src=\"/js/zico.js\" defer></script>");
    }

    /** htmx starts as soon as it is there, and the detail pane loads by itself: its answer needs the script's listeners. */
    @Test
    void theScriptOfTheConsoleRunsBeforeHtmx() {
        String html = page(null);

        assertThat(html.indexOf("js/zico.js")).isPositive().isLessThan(html.indexOf(HTMX));
    }

    @Test
    void layoutPutsABodyIntoTheFrameOfThePages() {
        String html = console.layout("A & B", "<main>body</main>", "<meta name=\"head\">");

        assertThat(html).contains("<!DOCTYPE html>", "<title>A &amp; B · zico</title>", "<main>body</main>",
                "<meta name=\"head\">", "<script src=\"" + HTMX + "\" defer></script>");
        assertThat(console.layout("A", "", null)).contains("<title>A · zico</title>").doesNotContain("null");
    }
}
