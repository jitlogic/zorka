package com.jitlogic.zico.app.ui;

import static com.jitlogic.zico.app.security.TestUsers.ALICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jitlogic.zico.app.DemoDataConfig;
import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.console.DemoData;
import com.jitlogic.zico.console.QueryStrings;
import com.jitlogic.zico.console.SpanQueryParams;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The console page and its rows fragment over the full context with {@link DemoData} in its own memory Store. */
@SpringBootTest(properties = "zico.store.memory.max-size=65MB")
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(DemoDataConfig.class)
class ConsolePageTest {

    static final String DIST_ROOT = DemoData.DIST_TRACE + "." + Span.hex(DemoData.DIST_ROOT_SPAN);
    static final String DIST_CHILD = DemoData.DIST_TRACE + "." + Span.hex(DemoData.DIST_CHILD_SPAN);
    static final String ERROR = DemoData.ERROR_TRACE + "." + Span.hex(DemoData.ERROR_SPAN);
    static final int PAGE_SIZE = 50;

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    AgentSessions sessions;

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse asAlice(String uri) throws Exception {
        return call(get(URI.create(uri)).with(user(ALICE).roles("USER")));
    }

    private Document page(String uri) throws Exception {
        MockHttpServletResponse r = asAlice(uri);
        assertThat(r.getStatus()).as(uri).isEqualTo(200);
        assertThat(r.getContentType()).startsWith("text/html");
        return Jsoup.parse(r.getContentAsString());
    }

    /** Rows of {@code /ui/spans}: {@code <tr>} elements are only kept by the parser inside a table. */
    private Document rows(String uri) throws Exception {
        MockHttpServletResponse r = asAlice(uri);
        assertThat(r.getStatus()).as(uri).isEqualTo(200);
        assertThat(r.getContentAsString()).startsWith("<tr");
        return Jsoup.parse("<table><tbody>" + r.getContentAsString() + "</tbody></table>");
    }

    private static List<String> selKeys(Document doc) {
        return doc.select("tr[data-sel]").eachAttr("data-sel");
    }

    private static Element row(Document doc, String sel) {
        Element tr = doc.selectFirst("tr[data-sel=" + sel + "]");
        assertThat(tr).as("row %s", sel).isNotNull();
        return tr;
    }

    /**
     * Holds the elements that request the detail pane, and only them, to abort an older request for it, so that its late
     * answer does not replace the newer one.
     */
    static void assertDetailRequestsReplaceEachOther(Document doc) {
        Elements sync = doc.select("[hx-sync]");
        assertThat(sync).containsExactlyElementsOf(doc.select("[hx-target=#detail]"));
        assertThat(sync.eachAttr("hx-sync")).containsOnly("#detail:replace");
    }

    // --- shell

    @Test
    void unauthenticatedRequestRedirectsToTheLoginPage() throws Exception {
        MockHttpServletResponse r = call(get("/"));

        assertThat(r.getStatus()).isEqualTo(302);
        assertThat(r.getRedirectedUrl()).endsWith("/login");
    }

    @Test
    void pageHasHeaderFilterBarListEmptyDetailSlotAndFooter() throws Exception {
        Document doc = page("/");

        assertThat(doc.title()).isEqualTo("Traces · zico");
        assertThat(doc.select("script[src='/js/theme.js']")).hasSize(1);
        assertThat(doc.select("script[src='/js/zico.js'][defer]")).hasSize(1);
        Element console = doc.getElementById("console");
        assertThat(console).isNotNull();
        assertThat(console.select("header, #filter-bar, main, footer")).hasSize(4);

        Element header = console.selectFirst("header");
        assertThat(header.selectFirst(".brand").text()).isEqualTo("ZICO");
        Element search = header.selectFirst("form[role=search] input[name=q]");
        assertThat(search).isNotNull();
        assertThat(header.select("label[for=" + search.id() + "]").text()).isEqualTo("Search");
        assertThat(header.selectFirst("button#theme-toggle[aria-label]")).isNotNull();

        String store = header.selectFirst("#store-status").text();
        assertThat(store).startsWith("store: memory · ").contains(" / 65 MB · " + DemoData.SPAN_COUNT + " spans · "
                + sessions.sessionCount() + " sessions");

        Element menu = header.selectFirst("details.menu.user");
        assertThat(menu.selectFirst("summary").text()).contains(ALICE);
        assertThat(menu.text()).contains("USER");
        Element logout = menu.selectFirst("form[action=/logout][method=post]");
        assertThat(logout.selectFirst("input[type=hidden][name=_csrf]").val()).isNotBlank();

        Element main = console.selectFirst("main");
        assertThat(main.attr("data-list-url")).isEqualTo("/");
        assertThat(main.select("table.t")).hasSize(1);
        Element detail = main.selectFirst("section#detail");
        assertThat(detail.attr("aria-label")).isEqualTo("Span details");
        assertThat(detail.childNodeSize()).as("empty detail slot").isZero();
        assertThat(detail.hasAttr("hx-get")).isFalse();

        Element footer = console.selectFirst("footer");
        assertThat(footer.text()).contains(PAGE_SIZE + " spans shown · newest first")
                .contains("j / k move · Enter open · Esc close · / search · e errors");
    }

    @Test
    void invalidFilterAnswers400WithThePageAndAClearLink() throws Exception {
        MockHttpServletResponse r = asAlice("/?min=abc&err=1");
        Document doc = Jsoup.parse(r.getContentAsString());

        assertThat(r.getStatus()).isEqualTo(400);
        assertThat(doc.getElementById("console")).isNotNull();
        Element err = doc.selectFirst("tr td.err");
        assertThat(err.text()).startsWith("Invalid filter — min: ");
        assertThat(err.selectFirst("a").text()).isEqualTo("clear filters");
        assertThat(err.selectFirst("a").attr("href")).isEqualTo("/");
        assertThat(doc.select("tr[data-sel]")).isEmpty();
        assertThat(doc.select(".chip")).isEmpty();
    }

    @Test
    void invalidFilterOfTheRowsFragmentAnswers400WithOneErrorRow() throws Exception {
        MockHttpServletResponse r = asAlice("/ui/spans?min=abc");
        Document doc = Jsoup.parse("<table><tbody>" + r.getContentAsString() + "</tbody></table>");

        assertThat(r.getStatus()).isEqualTo(400);
        assertThat(doc.select("tr")).hasSize(1);
        assertThat(doc.selectFirst("tr td.err").text()).startsWith("Invalid filter — min: ");
    }

    /** Beside its mark the console brings headers of its own; here Spring Security writes them, as on every other page. */
    @Test
    void answersCarryTheMarkOfTheConsoleAndTheHeadersOfSpringSecurity() throws Exception {
        for (String uri : List.of("/", "/?min=abc", "/ui/spans", "/ui/spans?min=abc", "/ui/detail/xyz/1",
                "/ui/detail/" + DemoData.DIST_TRACE + "/" + Span.hex(DemoData.DIST_ROOT_SPAN))) {
            MockHttpServletResponse r = asAlice(uri);

            assertThat(r.getHeaders("Cache-Control")).as(uri)
                    .containsExactly("no-cache, no-store, max-age=0, must-revalidate");
            assertThat(r.getHeaders("X-Content-Type-Options")).as(uri).containsExactly("nosniff");
            assertThat(r.getHeaders("X-Frame-Options")).as(uri).containsExactly("DENY");
            assertThat(r.getHeader("Content-Security-Policy")).as(uri).isNull();
            assertThat(r.getHeader("ETag")).as(uri).isNull();
            assertThat(r.getHeaders("X-Zico")).as(uri).containsExactly("1");
        }
    }

    // --- paging

    @Test
    void firstPageHasPageSizeRowsNewestFirstAndASentinel() throws Exception {
        Document doc = page("/");

        List<String> keys = selKeys(doc);
        assertThat(keys).hasSize(PAGE_SIZE);
        assertThat(keys.get(0)).startsWith(DemoData.PLAIN_TRACE + ".");
        List<Instant> times = doc.select("tr[data-sel] time").stream().map(t -> Instant.parse(t.attr("datetime")))
                .toList();
        assertThat(times).isSortedAccordingTo((a, b) -> b.compareTo(a));
        Element last = doc.select("tbody tr").last();
        assertThat(last.hasAttr("data-sel")).isFalse();
        assertThat(last.attr("hx-trigger")).isEqualTo("intersect once");
        assertThat(last.attr("hx-swap")).isEqualTo("outerHTML");
        assertThat(last.attr("hx-get")).isEqualTo("/ui/spans?offset=" + PAGE_SIZE);
        assertThat(last.text()).isEqualTo("Loading more…");
        assertThat(doc.select("tr[hx-trigger]")).hasSize(1);
    }

    @Test
    void followingTheSentinelsYieldsEverySpanExactlyOnce() throws Exception {
        Document doc = page("/");
        List<String> all = new ArrayList<>(selKeys(doc));
        Element sentinel = doc.selectFirst("tr[hx-trigger]");
        int fragments = 0;
        while (sentinel != null) {
            Document next = rows(sentinel.attr("hx-get"));
            all.addAll(selKeys(next));
            sentinel = next.selectFirst("tr[hx-trigger]");
            fragments++;
            assertThat(fragments).isLessThan(10);
        }

        assertThat(all).hasSize(DemoData.SPAN_COUNT);
        assertThat(new HashSet<>(all)).hasSize(DemoData.SPAN_COUNT);
        assertThat(fragments).isEqualTo(2);
    }

    @Test
    void relativeRangeKeepsSinceInTheSentinelUrlAndPinsTheTimeSeparately() throws Exception {
        Document doc = page("/?since=36500d");

        String next = doc.select("tbody tr").last().attr("hx-get");
        assertThat(next).matches("/ui/spans\\?since=36500d&offset=" + PAGE_SIZE + "&at=[0-9T:.\\-]+Z");
        Instant.parse(next.substring(next.indexOf("&at=") + 4));
    }

    @Test
    void absoluteRangeNeedsNoPinnedTime() throws Exception {
        Document doc = page("/?from=2000-01-01T00:00:00Z");

        assertThat(doc.select("tbody tr").last().attr("hx-get"))
                .isEqualTo("/ui/spans?from=2000-01-01T00:00:00Z&offset=" + PAGE_SIZE);
    }

    @Test
    void rowsLoadedThroughTheSentinelOfARelativeRangeKeepSinceInTheirUrls() throws Exception {
        Document doc = page("/?since=36500d");
        Element sentinel = doc.selectFirst("tr[hx-trigger]");
        List<Element> later = new ArrayList<>();
        while (sentinel != null) {
            Document next = rows(sentinel.attr("hx-get"));
            later.addAll(next.select("tr[data-sel]"));
            sentinel = next.selectFirst("tr[hx-trigger]");
        }

        assertThat(later).hasSize(DemoData.SPAN_COUNT - PAGE_SIZE);
        for (Element tr : later) {
            String sel = tr.attr("data-sel");
            assertThat(tr.attr("hx-push-url")).isEqualTo("/?since=36500d&sel=" + sel);
            assertThat(tr.attr("hx-get")).isEqualTo("/ui/detail/" + sel.replace('.', '/') + "?since=36500d&tab=span");
        }
    }

    @Test
    void rowsFragmentResolvesARelativeRangeAtThePinnedTime() throws Exception {
        String at = DemoData.SPECIALS.plusSeconds(10).toString();

        Document pinned = rows("/ui/spans?since=30s&offset=0&at=" + at);
        assertThat(row(pinned, DIST_ROOT)).isNotNull();
        assertThat(pinned.select("tr[data-sel]")).hasSizeLessThan(DemoData.SPAN_COUNT);

        MockHttpServletResponse unpinned = asAlice("/ui/spans?since=30s&offset=0");
        assertThat(unpinned.getContentAsString()).contains("No spans match these filters").doesNotContain("data-sel");
        MockHttpServletResponse past = asAlice("/ui/spans?since=30s&offset=0&at=2000-01-01T00:00:00Z");
        assertThat(past.getContentAsString()).contains("No spans match these filters").doesNotContain("data-sel");
    }

    @Test
    void pinnedTimeAtTheEdgeOfTheInstantRangeAnswers400() throws Exception {
        MockHttpServletResponse r = asAlice("/ui/spans?since=1h&at=-1000000000-01-01T00:00:00Z");

        assertThat(r.getStatus()).isEqualTo(400);
        assertThat(r.getContentAsString()).contains("Invalid filter — at: ");
    }

    @Test
    void invalidPinnedTimeOfTheRowsFragmentAnswers400() throws Exception {
        MockHttpServletResponse r = asAlice("/ui/spans?since=1h&at=yesterday");

        assertThat(r.getStatus()).isEqualTo(400);
        assertThat(r.getContentAsString()).contains("Invalid filter — at: ");
    }

    @Test
    void noMatchShowsOneMutedRow() throws Exception {
        Document doc = page("/?a.component=nonexistent");

        assertThat(doc.select("tbody tr")).hasSize(1);
        assertThat(doc.selectFirst("tbody tr td").text()).isEqualTo("No spans match these filters");
        assertThat(doc.selectFirst("footer").text()).contains("0 spans shown");
    }

    // --- filters

    @Test
    void activeFiltersShowAsChipsWithCrossLinksAndPressedToggle() throws Exception {
        Document doc = page("/?err=1&min=500ms&a.component=db");

        assertThat(doc.select("#filter-bar .chip").eachText()).containsExactly("errors only ×", "≥ 500ms ×",
                "component: db ×");
        assertThat(doc.select("#filter-bar .chip a").eachAttr("href")).containsExactly(
                "/?min=500ms&a.component=db", "/?err=1&a.component=db", "/?err=1&min=500ms");
        assertThat(doc.selectFirst("#filter-bar a#errors-toggle").attr("aria-pressed")).isEqualTo("true");
        assertThat(doc.selectFirst("#filter-bar a.clear-all").attr("href")).isEqualTo("/");
        assertThat(selKeys(doc)).isEmpty();
    }

    @Test
    void filtersListOnlyMatchingSpans() throws Exception {
        Document doc = page("/?err=1&min=500ms&a.component=http");

        assertThat(selKeys(doc)).containsExactly(ERROR);
        assertThat(doc.selectFirst("footer").text()).contains("1 spans shown");
        assertThat(doc.selectFirst("#filter-bar a#errors-toggle").attr("aria-pressed")).isEqualTo("true");
    }

    @Test
    void withoutFiltersTheTogglesAreNotPressed() throws Exception {
        Document doc = page("/");

        assertThat(doc.selectFirst("#filter-bar a#errors-toggle").attr("aria-pressed")).isEqualTo("false");
        assertThat(doc.selectFirst("#filter-bar a#errors-toggle").attr("href")).isEqualTo("/?err=1");
        assertThat(doc.select("#filter-bar .chip")).isEmpty();
    }

    @Test
    void oneMenuPerFilterDefListsTheStoresValues() throws Exception {
        Document doc = page("/");

        List<Element> menus = doc.select("#filter-bar details.menu[data-attr]");
        assertThat(menus).extracting(m -> m.attr("data-attr")).containsExactly("component", "local.service");
        List<String> component = menus.get(0).select("a").eachAttr("href");
        for (String c : DemoData.COMPONENTS) {
            assertThat(component).contains("/?a.component=" + c);
        }
        assertThat(menus.get(1).select("a").eachAttr("href")).contains("/?a.local.service=backend",
                "/?a.local.service=frontend", "/");
        assertThat(menus.get(0).selectFirst("summary").text()).isEqualTo("Component");
    }

    @Test
    void timePresetsLinkToTheirRanges() throws Exception {
        Document doc = page("/");

        Element presets = doc.selectFirst("#filter-bar .presets");
        assertThat(presets.select("a").eachText()).containsExactly("15m", "1h", "6h", "24h");
        assertThat(presets.select("a").eachAttr("href")).containsExactly("/?since=15m", "/?since=1h", "/?since=6h",
                "/?since=1d");
        assertThat(doc.select("#filter-bar form[data-custom-range] input[type=datetime-local]")).hasSize(2);
    }

    @Test
    void everyFilterLinkIsCanonical() throws Exception {
        for (String uri : List.of("/", "/?err=1&min=500ms&a.component=db", "/?since=1h&q=a+b&a.local.service=backend")) {
            Document doc = page(uri);
            List<String> hrefs = doc.select("#filter-bar a[href]").eachAttr("href");
            assertThat(hrefs).as(uri).isNotEmpty();
            for (String href : hrefs) {
                String query = href.contains("?") ? href.substring(href.indexOf('?') + 1) : "";
                assertThat(SpanQueryParams.parse(QueryStrings.decode(query)).toQueryString()).as(href)
                        .isEqualTo(query);
            }
        }
    }

    @Test
    void filterLinksRequestTheWholeConsoleThroughHtmx() throws Exception {
        List<Element> links = new ArrayList<>(page("/?err=1&min=1s").select("#filter-bar a[href]"));
        links.add(Jsoup.parse(asAlice("/?min=abc").getContentAsString()).selectFirst("tr td.err a"));

        assertThat(links).hasSizeGreaterThan(15);
        for (Element link : links) {
            assertThat(link.attr("hx-get")).as(link.outerHtml()).isEqualTo(link.attr("href"));
            assertThat(link.attr("hx-target")).as(link.outerHtml()).isEqualTo("#console");
            assertThat(link.attr("hx-select")).as(link.outerHtml()).isEqualTo("#console");
            assertThat(link.attr("hx-swap")).as(link.outerHtml()).isEqualTo("outerHTML");
            assertThat(link.attr("hx-push-url")).as(link.outerHtml()).isEqualTo("true");
        }
    }

    @Test
    void searchFormCarriesTheOtherParametersInCanonicalOrder() throws Exception {
        Element form = page("/?err=1&q=timeout&a.component=http").selectFirst("header form[role=search]");

        assertThat(form.attr("action")).isEqualTo("/");
        assertThat(form.attr("method")).isEqualTo("get");
        assertThat(form.select("input").eachAttr("name")).containsExactly("err", "q", "a.component");
        assertThat(form.selectFirst("input[name=q]").val()).isEqualTo("timeout");
        assertThat(form.attr("hx-target")).isEqualTo("#console");
    }

    // --- rows

    @Test
    void rootSpanOfATraceLinksToItsTraceTab() throws Exception {
        Document doc = page("/");

        Element link = row(doc, DIST_ROOT).selectFirst("td.desc a.trace-link");
        assertThat(link.text()).isEqualTo("⤷ 4 spans");
        assertThat(link.attr("href")).isEqualTo("/?sel=" + DIST_ROOT + "&tab=trace");
        assertThat(link.attr("hx-get")).isEqualTo("/ui/detail/" + DemoData.DIST_TRACE + "/"
                + Span.hex(DemoData.DIST_ROOT_SPAN) + "?tab=trace");
        assertThat(link.attr("hx-target")).isEqualTo("#detail");
        assertThat(link.attr("hx-push-url")).isEqualTo("/?sel=" + DIST_ROOT + "&tab=trace");
        assertThat(link.attr("hx-trigger")).isEqualTo("click consume");
        assertThat(doc.select("a.trace-link")).hasSize(1);
        assertThat(row(doc, DIST_CHILD).select("a.trace-link")).isEmpty();
    }

    @Test
    void errorSpanIsMarkedInItsDescriptionAndBar() throws Exception {
        Element tr = row(page("/"), ERROR);

        assertThat(tr.selectFirst("td.desc").hasClass("err")).isTrue();
        assertThat(tr.selectFirst("td.dur .bar").hasClass("err")).isTrue();
        assertThat(row(page("/"), DIST_ROOT).selectFirst("td.desc").hasClass("err")).isFalse();
        assertThat(row(page("/"), DIST_ROOT).selectFirst("td.dur .bar").hasClass("err")).isFalse();
    }

    @Test
    void everyRowRequestsItsDetailAndPushesItsSelectionUrl() throws Exception {
        Document doc = page("/");

        for (Element tr : doc.select("tr[data-sel]")) {
            String sel = tr.attr("data-sel");
            String[] ids = sel.split("\\.");
            assertThat(tr.attr("hx-get")).isEqualTo("/ui/detail/" + ids[0] + "/" + ids[1] + "?tab=span");
            assertThat(tr.attr("hx-target")).isEqualTo("#detail");
            assertThat(tr.attr("hx-push-url")).isEqualTo("/?sel=" + sel);
        }
    }

    @Test
    void rowKeepsFiltersInItsUrlsAndCellsShowTheSpan() throws Exception {
        Document doc = page("/?err=1&a.component=http");

        Element tr = row(doc, ERROR);
        assertThat(tr.attr("hx-get")).isEqualTo("/ui/detail/" + DemoData.ERROR_TRACE + "/"
                + Span.hex(DemoData.ERROR_SPAN) + "?err=1&a.component=http&tab=span");
        assertThat(tr.attr("hx-push-url")).isEqualTo("/?err=1&a.component=http&sel=" + ERROR);
        assertThat(tr.select("td").eachText().get(1)).startsWith("1.50 s");
        assertThat(tr.selectFirst("td.ic svg title").text()).isEqualTo("http");
        assertThat(tr.select("td").get(3).text()).isEqualTo("backend");
        assertThat(tr.selectFirst("td.desc").attr("title")).isEqualTo("/billing/charge");
        assertThat(tr.selectFirst("td.desc").text()).isEqualTo("/billing/charge");
    }

    @Test
    void selectionInTheUrlMarksTheRowAndLoadsTheDetail() throws Exception {
        Document doc = page("/?sel=" + ERROR + "&tab=tree");

        assertThat(doc.select("tr.sel")).hasSize(1);
        assertThat(row(doc, ERROR).hasClass("sel")).isTrue();
        Element detail = doc.selectFirst("#detail");
        assertThat(detail.attr("hx-get")).isEqualTo("/ui/detail/" + DemoData.ERROR_TRACE + "/"
                + Span.hex(DemoData.ERROR_SPAN) + "?tab=tree");
        assertThat(detail.attr("hx-trigger")).isEqualTo("load");
        assertThat(detail.childNodeSize()).isZero();
        assertThat(doc.selectFirst("main").attr("data-list-url")).isEqualTo("/");
    }

    @Test
    void invalidSelectionIsIgnoredAndUnknownTabIsSpan() throws Exception {
        Document bad = page("/?sel=nonsense");
        Document tab = page("/?sel=" + ERROR + "&tab=bogus");

        assertThat(bad.select("tr.sel")).isEmpty();
        assertThat(bad.selectFirst("#detail").hasAttr("hx-get")).isFalse();
        assertThat(tab.selectFirst("#detail").attr("hx-get")).endsWith("?tab=span");
    }

    @Test
    void filtersDropTheSelectionFromLinksButTheListUrlKeepsTheFilters() throws Exception {
        Document doc = page("/?err=1&sel=" + ERROR);

        assertThat(doc.selectFirst("main").attr("data-list-url")).isEqualTo("/?err=1");
        assertThat(doc.select("#filter-bar a[href]").eachAttr("href")).noneMatch(h -> h.contains("sel="));
    }

    @Test
    void everyRowTimeIsIsoUtcWithItsFormat() throws Exception {
        Document doc = page("/");

        List<Element> times = doc.select("tr[data-sel] time");
        assertThat(times).hasSize(PAGE_SIZE);
        for (Element t : times) {
            assertThat(Instant.parse(t.attr("datetime"))).isNotNull();
            assertThat(t.attr("datetime")).endsWith("Z");
            assertThat(t.attr("data-fmt")).isEqualTo("time");
            assertThat(t.text()).matches("\\d\\d:\\d\\d:\\d\\d\\.\\d{3}");
        }
        assertThat(times.get(0).attr("datetime")).isEqualTo("2026-12-17T11:00:04.000Z");
    }

    @Test
    void everyRequestOfARowForTheDetailPaneReplacesTheOlderOne() throws Exception {
        Document first = page("/");
        Document next = rows("/ui/spans?offset=" + PAGE_SIZE);

        for (Document doc : List.of(first, next)) {
            assertDetailRequestsReplaceEachOther(doc);
            assertThat(doc.select("tr[data-sel][hx-sync]")).isNotEmpty();
        }
        assertThat(first.select("a.trace-link[hx-sync]")).hasSize(1);
    }

    // --- metrics

    @Test
    void pageAndRowsAreTimedUnderTheUiChannel() throws Exception {
        page("/");
        rows("/ui/spans?offset=50");

        String metrics = call(get("/actuator/prometheus")).getContentAsString();
        assertThat(metrics.lines().filter(l -> l.startsWith("zico_user_seconds_count")).toList())
                .anyMatch(l -> l.contains("channel=\"ui\"") && l.contains("action=\"ui-page\""))
                .anyMatch(l -> l.contains("channel=\"ui\"") && l.contains("action=\"ui-rows\""));
    }

    /** Security off: no sign-in, no user menu. */
    @Nested
    @TestPropertySource(properties = "zico.security.enabled=false")
    class SecurityOff {

        @Test
        void pageRendersWithoutAUserMenu() throws Exception {
            MockHttpServletResponse r = call(get("/"));
            Document doc = Jsoup.parse(r.getContentAsString());

            assertThat(r.getStatus()).isEqualTo(200);
            assertThat(doc.select("details.user")).isEmpty();
            assertThat(doc.select("form[action=/logout]")).isEmpty();
            assertThat(doc.select("tr[data-sel]")).hasSize(PAGE_SIZE);
        }
    }
}
