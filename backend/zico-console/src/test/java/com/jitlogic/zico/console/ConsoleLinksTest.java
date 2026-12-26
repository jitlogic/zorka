package com.jitlogic.zico.console;

import static org.assertj.core.api.Assertions.assertThat;

import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.IngestResult;
import com.jitlogic.zico.collector.RawDumpReplay;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import com.jitlogic.zico.testkit.Call;
import com.jitlogic.zico.testkit.TraceBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Every page, fragment and tab of the {@link Console}, once with the link root {@code /} and once with {@code ./}. */
class ConsoleLinksTest {

    private static final String BIG_TRACE = "b160b160b160b160b160b160b160b160";
    private static final long BIG_SPAN = 0x0b160001L;
    private static final String DIST = "ui/detail/" + DemoData.DIST_TRACE + "/" + Span.hex(DemoData.DIST_ROOT_SPAN);
    private static final String TREE = "ui/detail/" + DemoData.TREE_TRACE + "/" + Span.hex(DemoData.TREE_SPAN);
    private static final String ERROR = "ui/detail/" + DemoData.ERROR_TRACE + "/" + Span.hex(DemoData.ERROR_SPAN);
    private static final String BIG = "ui/detail/" + BIG_TRACE + "/" + Span.hex(BIG_SPAN);
    private static final String ALL_FILTERS = "trace=" + DemoData.DIST_TRACE + "&span=" + Span.hex(DemoData.DIST_ROOT_SPAN)
            + "&roots=1&err=1&min=10ms&since=1h&q=x&a.component=http&a.local.service=frontend";

    private static final Set<String> URLS =
            Set.of("href", "src", "action", "formaction", "hx-get", "hx-post", "hx-push-url", "data-list-url");

    private static final TraceStore STORE = new MemoryStore(new MemoryStoreConfig(64L << 20));

    private final Console absolute = console("/", "/some/htmx.js");
    private final Console relative = console("./", "./other/htmx.js");

    /** {@code path} is null for a page of the application in the console's frame. */
    record View(String name, String path, String query, ConsoleRequest.Page page) {

        static View of(String path, String query) {
            return new View(path + "?" + query, path, query, null);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static final View USER_MENU = new View("user menu and notice", "", "", new ConsoleRequest.Page(
            new ConsoleRequest.User("ada", "ADMIN", "_csrf", "t0ken"), 3, "<meta name=\"probe\">", "notice"));
    private static final View LAYOUT = new View("layout", null, null, null);

    static List<View> views() {
        return List.of(
                View.of("", ""),
                View.of("", ALL_FILTERS),
                View.of("", "from=2026-12-17T10:00:00Z&to=2026-12-17T10:30:00Z"),
                View.of("", "sel=" + DemoData.TREE_TRACE + "." + Span.hex(DemoData.TREE_SPAN) + "&tab=tree"),
                USER_MENU,
                View.of("", "min=abc"),
                View.of("ui/spans", "since=30d"),
                View.of("ui/spans", "q=nothing-has-this"),
                View.of("ui/spans", "min=abc"),
                View.of(DIST, ""),
                View.of(DIST, "a.component=http"),
                View.of(DIST, "tab=trace"),
                View.of(TREE, "tab=tree"),
                View.of(TREE, "tab=stats&err=1"),
                View.of(ERROR, ""),
                View.of(BIG, "tab=tree"),
                View.of("ui/detail/xyz/1", ""),
                View.of("ui/detail/" + DemoData.DIST_TRACE + "/1", ""),
                LAYOUT);
    }

    @BeforeAll
    static void load() {
        AgentSessions sessions =
                new AgentSessions(STORE, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC());
        DemoData.load(sessions);
        Call big = Call.of("com.example.Big", "run", "()V").begin("job", DemoData.SPECIALS.toEpochMilli())
                .at(0, 1_000_000_000L).traceId(BIG_TRACE).spanId(BIG_SPAN).attr("component", "job");
        for (int i = 0; i < CallTreeRows.MAX_ROWS + 5; i++) {
            big.child(Call.of("com.example.Big", "step", "()V").at(i * 10_000L, 5_000));
        }
        List<IngestResult> results =
                RawDumpReplay.into(sessions, new TraceBuilder(7).encode(big).entries("b16b16", true));
        assertThat(results).last().isEqualTo(IngestResult.accepted(1));
    }

    private static Console console(String linkRoot, String htmxUrl) {
        return new Console(STORE, Clock.fixed(DemoData.SPECIALS.plusSeconds(60), ZoneOffset.UTC),
                new UiSettings(null, null, null), linkRoot, htmxUrl);
    }

    private static Document render(Console console, View view) {
        if (view.path() == null) {
            return Jsoup.parse(console.layout("Sign in", "<main>body</main>", null));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            console.handle(new ConsoleRequest("GET", view.path(), QueryStrings.decode(view.query()), null, view.page()))
                    .writeTo(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String html = out.toString(StandardCharsets.UTF_8);
        if (!view.path().equals("ui/spans")) {
            return Jsoup.parse(html);
        }
        // the parser keeps rows only inside a table
        Document rows = Jsoup.parse("<table><tbody>" + html + "</tbody></table>");
        assertThat(rows.select("tr")).isNotEmpty();
        return rows;
    }

    // --- link root

    @ParameterizedTest
    @MethodSource("views")
    void everyUrlIsTheLinkRootAndTheSamePath(View view) {
        List<Element> withSlash = render(absolute, view).getAllElements();
        List<Element> withDot = render(relative, view).getAllElements();

        assertThat(withDot).hasSameSizeAs(withSlash);
        for (int i = 0; i < withSlash.size(); i++) {
            Element element = withDot.get(i);
            assertThat(element.attributes().size()).isEqualTo(withSlash.get(i).attributes().size());
            for (Attribute was : withSlash.get(i).attributes()) {
                String expected = was.getValue();
                if (expected.equals("/some/htmx.js")) {
                    expected = "./other/htmx.js";
                } else if (URLS.contains(was.getKey()) && expected.startsWith("/")) {
                    expected = "." + expected;
                }
                assertThat(element.attr(was.getKey())).as("%s of %s", was.getKey(), element.tagName())
                        .isEqualTo(expected);
            }
        }
    }

    @ParameterizedTest
    @MethodSource("views")
    void noUrlStartsWithASlashWithARelativeLinkRoot(View view) {
        for (Element element : render(relative, view).getAllElements()) {
            for (Attribute attribute : element.attributes()) {
                if (URLS.contains(attribute.getKey()) || attribute.getKey().startsWith("hx-")) {
                    assertThat(attribute.getValue()).as(attribute.getKey()).doesNotStartWith("/");
                }
            }
        }
    }

    @Test
    void theTreeNamesTheJsonApiBelowTheLinkRootWhenRowsAreLeftOut() {
        View view = View.of(BIG, "tab=tree");
        String api = "api/traces/" + BIG_TRACE + "/spans/" + Span.hex(BIG_SPAN) + "/tree";

        assertThat(render(absolute, view).select("tr.notice code").text()).isEqualTo("/" + api);
        assertThat(render(relative, view).select("tr.notice code").text()).isEqualTo("./" + api);
    }

    @Test
    void theFormsOfTheFiltersAreMarkedForTheScriptAndTheSignOutFormIsNot() {
        Document page = render(relative, USER_MENU);

        assertThat(page.select("form[data-query]").eachAttr("action")).containsExactly("./", "./");
        assertThat(page.select("form:not([data-query])").eachAttr("action")).containsExactly("./logout");
    }

    // --- nothing inline

    @ParameterizedTest
    @MethodSource("views")
    void nothingIsInlineThatAPolicyWouldBlock(View view) {
        assertThat(InlineCode.in(render(absolute, view))).isEmpty();
        assertThat(InlineCode.in(render(relative, view))).isEmpty();
    }

    @Test
    void theCheckFindsEveryKindOfInlineCode() {
        assertThat(InlineCode.in(Jsoup.parse("<style>a{}</style><script>x()</script><script src=\"a.js\"></script>"
                + "<p style=\"width:1px\" onclick=\"x()\"></p><a href=\"javascript:x()\"></a>"))).hasSize(5);
    }

    @Test
    void sizesAreDataThatTheScriptApplies() {
        assertThat(render(relative, View.of("ui/spans", "")).select(".bar i[data-w]").eachAttr("data-w"))
                .isNotEmpty().allMatch(w -> w.matches("\\d+"));
        assertThat(render(relative, View.of(DIST, "tab=trace")).select(".trow").eachAttr("data-pad"))
                .containsExactly("0", "16", "32", "16");
        assertThat(render(relative, View.of(TREE, "tab=tree")).select("td.mcell").eachAttr("data-pad"))
                .startsWith("6", "20", "34");
    }

    @Test
    void everyPageKeepsHtmxFromAddingAStyleOfItsOwn() {
        for (View view : List.of(View.of("", ""), LAYOUT)) {
            assertThat(render(relative, view).select("head meta[name=htmx-config]").attr("content"))
                    .isEqualTo("{\"includeIndicatorCSS\":false}");
        }
    }
}
