package com.jitlogic.zico.app.ui;

import static com.jitlogic.zico.app.security.TestUsers.ALICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jitlogic.zico.app.DemoDataConfig;
import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.console.ConsoleUrls;
import com.jitlogic.zico.console.ExceptionView;
import com.jitlogic.zico.console.DemoData;
import com.jitlogic.zico.console.SpanQueryParams;
import com.jitlogic.zico.console.SpanView;
import java.net.URI;
import java.util.List;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.LinkedMultiValueMap;

/** The detail pane over the full context with {@link DemoData} in its own memory Store. */
@SpringBootTest(properties = "zico.store.memory.max-size=67MB")
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(DemoDataConfig.class)
class DetailControllerTest {

    static final String DIST_ROOT = Span.hex(DemoData.DIST_ROOT_SPAN);
    static final String ERROR = Span.hex(DemoData.ERROR_SPAN);
    static final String TREE = Span.hex(DemoData.TREE_SPAN);
    static final ConsoleUrls URLS = new ConsoleUrls("/");

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    TraceStore store;

    private MockHttpServletResponse call(String uri) throws Exception {
        return mvc.perform(get(URI.create(uri)).with(user(ALICE).roles("USER"))).andReturn().getResponse();
    }

    private Document pane(String uri) throws Exception {
        MockHttpServletResponse r = call(uri);
        assertThat(r.getStatus()).as(uri).isEqualTo(200);
        assertThat(r.getContentType()).startsWith("text/html");
        return Jsoup.parse(r.getContentAsString());
    }

    private static String url(String trace, String span, String query) {
        return "/ui/detail/" + trace + "/" + span + (query.isEmpty() ? "" : "?" + query);
    }

    private SpanView view(String trace, long span) {
        return DemoData.view(store, trace, span);
    }

    private static Element only(Document doc, String css) {
        assertThat(doc.select(css)).as(css).hasSize(1);
        return doc.selectFirst(css);
    }

    // --- header and tabs

    @Test
    void withoutATabTheSpanTabShowsHeaderAndFourTabs() throws Exception {
        Document doc = pane(url(DemoData.DIST_TRACE, DIST_ROOT, ""));
        SpanView v = view(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN);

        Element head = only(doc, ".detail-head");
        assertThat(head.selectFirst(".desc").text()).isEqualTo(v.description());
        Element time = head.selectFirst("time[data-fmt=datetime]");
        assertThat(time.attr("datetime")).isEqualTo("2026-12-17T11:00:00.000Z");
        assertThat(time.text()).isEqualTo("2026-12-17 11:00:00.000");
        assertThat(head.selectFirst(".meta").text()).contains("duration " + v.duration() + " · calls " + v.calls()
                + " · recorded " + v.recs() + " · errors " + v.errors());
        assertThat(head.selectFirst("button[data-close-detail][aria-label=Close]")).isNotNull();

        assertThat(doc.select(".tabs[role=tablist] a.tab[role=tab]").eachText())
                .containsExactly("Span", "Call tree", "Stats", "Trace");
        assertThat(doc.select("a.tab[aria-selected=true]").eachText()).containsExactly("Span");
        assertThat(doc.select(".attrs")).isNotEmpty();
    }

    @Test
    void eachTabLinkLoadsThePaneAndPushesTheSelectionUrl() throws Exception {
        String query = "err=1&a.component=http";
        SpanQueryParams params = SpanQueryParams.parse(new LinkedMultiValueMap<>(java.util.Map.of(
                "err", List.of("1"), "a.component", List.of("http"))));
        Document doc = pane(url(DemoData.DIST_TRACE, DIST_ROOT, query));

        for (Element a : doc.select("a.tab")) {
            String tab = a.attr("hx-get").replaceAll(".*tab=", "");
            String select = URLS.selectUrl(params, DemoData.DIST_TRACE, DIST_ROOT, tab);
            assertThat(a.attr("hx-push-url")).as(tab).isEqualTo(select);
            assertThat(a.attr("href")).as(tab).isEqualTo(select);
            assertThat(a.attr("hx-get")).as(tab)
                    .isEqualTo(URLS.detailUrl(params, DemoData.DIST_TRACE, DIST_ROOT, tab));
            assertThat(a.attr("hx-target")).isEqualTo("#detail");
        }
        assertThat(doc.select("a.tab").eachAttr("hx-push-url")).containsExactly(
                "/?err=1&a.component=http&sel=" + DemoData.DIST_TRACE + "." + DIST_ROOT,
                "/?err=1&a.component=http&sel=" + DemoData.DIST_TRACE + "." + DIST_ROOT + "&tab=tree",
                "/?err=1&a.component=http&sel=" + DemoData.DIST_TRACE + "." + DIST_ROOT + "&tab=stats",
                "/?err=1&a.component=http&sel=" + DemoData.DIST_TRACE + "." + DIST_ROOT + "&tab=trace");
    }

    @Test
    void anUnknownTabIsTheSpanTab() throws Exception {
        Document doc = pane(url(DemoData.DIST_TRACE, DIST_ROOT, "tab=bogus"));

        assertThat(doc.select("a.tab[aria-selected=true]").eachText()).containsExactly("Span");
    }

    @Test
    void anErrorSpanIsShownInTheErrorColour() throws Exception {
        Document doc = pane(url(DemoData.ERROR_TRACE, ERROR, ""));

        assertThat(only(doc, ".detail-head .desc").hasClass("err")).isTrue();
    }

    // --- Span tab

    @Test
    void spanTabListsAttributesSortedWithCopyButtonsAndFilterLinks() throws Exception {
        Document doc = pane(url(DemoData.DIST_TRACE, DIST_ROOT, "tab=span"));
        SpanView v = view(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN);

        List<String> keys = doc.select(".attrs:not(.ids) .k").eachText();
        assertThat(keys).isNotEmpty().isSorted().containsExactlyElementsOf(v.attrs().keySet());
        for (var e : v.attrs().entrySet()) {
            Element copy = doc.selectFirst("button.copy[aria-label='Copy " + e.getKey() + "']");
            assertThat(copy).as(e.getKey()).isNotNull();
            assertThat(copy.attr("data-copy")).isEqualTo(e.getValue());
            assertThat(copy.attr("type")).isEqualTo("button");
        }
        Element filter = doc.selectFirst("a.filter[href*='a.component=http']");
        assertThat(filter).isNotNull();
        assertThat(filter.attr("href")).isEqualTo("/?a.component=http");
        assertThat(filter.attr("hx-target")).isEqualTo("#console");
        assertThat(doc.select("a.unfilter")).isEmpty();
    }

    @Test
    void activeAttributeFilterShowsUnfilterAndTheOthersAddTheirFilter() throws Exception {
        Document doc = pane(url(DemoData.DIST_TRACE, DIST_ROOT, "a.component=http"));
        SpanView v = view(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN);

        Element unfilter = only(doc, "a.unfilter");
        assertThat(unfilter.attr("href")).isEqualTo("/");
        assertThat(unfilter.closest(".v").previousElementSibling().text()).isEqualTo("component");
        assertThat(doc.select("a.filter")).hasSize(v.attrs().size() - 1);
        Element service = doc.selectFirst("a.filter[href*='a.local.service=frontend']");
        assertThat(service).isNotNull();
        assertThat(service.attr("href")).isEqualTo("/?a.component=http&a.local.service=frontend");
    }

    @Test
    void spanTabShowsTraceSpanAndParentIds() throws Exception {
        Document root = pane(url(DemoData.DIST_TRACE, DIST_ROOT, ""));
        Document child = pane(url(DemoData.DIST_TRACE, Span.hex(DemoData.DIST_CHILD_SPAN), ""));

        assertThat(root.select(".ids .k").eachText()).containsExactly("trace id", "span id");
        assertThat(root.select(".ids .vt").eachText()).containsExactly(DemoData.DIST_TRACE, DIST_ROOT);
        assertThat(child.select(".ids .k").eachText()).containsExactly("trace id", "span id", "parent id");
        assertThat(child.select(".ids .vt").eachText())
                .containsExactly(DemoData.DIST_TRACE, Span.hex(DemoData.DIST_CHILD_SPAN), DIST_ROOT);
        assertThat(child.select(".ids button.copy").eachAttr("data-copy"))
                .containsExactly(DemoData.DIST_TRACE, Span.hex(DemoData.DIST_CHILD_SPAN), DIST_ROOT);
    }

    @Test
    void spanTabShowsTheExceptionWithItsCauseAndACopyButton() throws Exception {
        Document doc = pane(url(DemoData.ERROR_TRACE, ERROR, ""));
        SpanView v = view(DemoData.ERROR_TRACE, DemoData.ERROR_SPAN);

        Element exc = only(doc, ".exc");
        assertThat(exc.select(".exc-head").eachText())
                .containsExactly("java.io.IOException: connection reset",
                        "Caused by: java.net.SocketException: broken pipe");
        assertThat(exc.select(".exc-frame").eachText()).containsExactly(
                "at com.example.billing.Gateway.post (Gateway.java:42)",
                "at java.net.Socket.write (Socket.java:1201)");
        assertThat(exc.select(".exc-head.err")).hasSize(2);
        Element copy = exc.selectFirst("button.copy");
        assertThat(copy.attr("data-copy")).isEqualTo(ExceptionView.of(v.exception()).copyText())
                .startsWith("java.io.IOException: connection reset\n\tat com.example.billing.Gateway.post")
                .contains("\nCaused by: java.net.SocketException: broken pipe\n\tat java.net.Socket.write");
    }

    @Test
    void aSpanWithoutAnExceptionHasNoExceptionBox() throws Exception {
        assertThat(pane(url(DemoData.DIST_TRACE, DIST_ROOT, "")).select(".exc")).isEmpty();
    }

    // --- Call tree tab

    private Document tree(String query) throws Exception {
        return pane(url(DemoData.TREE_TRACE, TREE, "tab=tree" + query));
    }

    /** The method cell text of every row, without the detail rows. */
    private static List<Element> treeRows(Document doc) {
        return doc.select("table[data-tree] tr[data-d]");
    }

    /** The first row of the method. */
    private static Element rowOf(Document doc, String method) {
        return treeRows(doc).stream().filter(r -> r.selectFirst(".m").text().equals(method)).findFirst()
                .orElseThrow(() -> new AssertionError("no row of " + method));
    }

    @Test
    void callTreeHasOneRowPerMethodCallWithDepthShareAndIndent() throws Exception {
        Document doc = tree("");
        List<Element> rows = treeRows(doc);

        assertThat(doc.select("a.tab[aria-selected=true]").eachText()).containsExactly("Call tree");
        assertThat(rows).hasSize(21);
        assertThat(rows.get(0).selectFirst(".m").text()).isEqualTo("com.example.tree.TreeController.handle()");
        assertThat(rows.stream().map(r -> r.attr("data-d")).toList()).startsWith("0", "1", "2", "3", "4", "5", "6", "7");
        for (Element r : rows) {
            int d = Integer.parseInt(r.attr("data-d"));
            assertThat(r.selectFirst("td.mcell").attr("data-pad")).isEqualTo(String.valueOf(6 + 14 * d));
            assertThat(Double.parseDouble(r.attr("data-p"))).isBetween(0.0, 100.0);
        }
        assertThat(Double.parseDouble(rows.get(0).attr("data-p"))).isEqualTo(100.0);
        assertThat(rows.get(0).select("td").get(1).text()).isEqualTo("100%");
        assertThat(rows.get(0).select("td").get(0).text()).isEqualTo("1.00 s");
        assertThat(rowOf(doc, "com.example.tree.OrderService.process()").select("td").get(1).text()).isEqualTo("65%");
        assertThat(rowOf(doc, "com.example.tree.Buffer.zero()").select("td").get(1).text()).isEqualTo("0.4%");
    }

    @Test
    void callTreeShowsTogglesOnlyOnNodesWithChildrenAndHeatOnThePercentCell() throws Exception {
        Document doc = tree("");

        assertThat(doc.select("tr[data-d] button.tg")).hasSize(10).allMatch(b -> b.text().equals("▾"));
        assertThat(rowOf(doc, "com.example.tree.Audit.line()").select("button.tg")).isEmpty();
        assertThat(rowOf(doc, "com.example.tree.AuditService.record()").select("button.tg")).hasSize(1);
        Element hot = rowOf(doc, "com.example.tree.OrderService.process()");
        assertThat(hot.select("td").get(1).classNames()).contains("heat-hi");
        assertThat(rowOf(doc, "com.example.tree.AuditService.record()").select("td").get(1).classNames())
                .contains("heat-mid");
        assertThat(rowOf(doc, "com.example.tree.Audit.line()").select("td").get(1).classNames()).contains("heat-lo");
    }

    @Test
    void callTreeShowsMethodCallsInErrorInTheErrorColour() throws Exception {
        Document doc = tree("");

        List<String> errors = treeRows(doc).stream().filter(r -> r.selectFirst("td.mcell").hasClass("err"))
                .map(r -> r.selectFirst(".m").text()).toList();
        assertThat(errors).containsExactly("com.example.tree.Shard.read()", "com.example.tree.Disk.seek()");
    }

    @Test
    void callTreeHasPreRenderedDetailRowsForAttributesAndExceptions() throws Exception {
        Document doc = tree("");

        Element audit = rowOf(doc, "com.example.tree.AuditService.record()");
        assertThat(audit.selectFirst(".m").hasAttr("data-detail")).isTrue();
        assertThat(audit.select(".dot")).hasSize(1);
        Element detail = audit.nextElementSibling();
        assertThat(detail.hasClass("cd")).isTrue();
        assertThat(detail.hasAttr("hidden")).isTrue();
        assertThat(detail.hasAttr("data-d")).isFalse();
        assertThat(detail.select(".attrs .k").eachText()).containsExactly("audit.action", "audit.user");
        assertThat(detail.select(".attrs .vt").eachText()).containsExactly("checkout", "alice");
        assertThat(detail.select("button.copy").eachAttr("data-copy")).containsExactly("checkout", "alice");
        assertThat(detail.select("a.filter, a.unfilter")).isEmpty();

        Element shard = rowOf(doc, "com.example.tree.Shard.read()");
        Element exc = shard.nextElementSibling();
        assertThat(exc.hasClass("cd")).isTrue();
        assertThat(exc.select(".exc-head").eachText()).containsExactly("java.sql.SQLException: shard read failed",
                "Caused by: java.net.SocketException: connection reset");
        assertThat(exc.selectFirst("button.copy").attr("data-copy"))
                .contains("java.sql.SQLException: shard read failed\n\tat com.example.tree.Shard.read (Shard.java:88)")
                .contains("\nCaused by: java.net.SocketException: connection reset\n\tat java.net.Socket.read");

        assertThat(rowOf(doc, "com.example.tree.Audit.line()").nextElementSibling().hasClass("cd")).isFalse();
        assertThat(doc.select("tr.cd")).hasSize(4); // root (the Span attributes), audit, Shard.read and Disk.seek
    }

    @Test
    void callTreeToolbarOffersFindAndThresholdsWithFiveSelected() throws Exception {
        Document doc = tree("");

        assertThat(doc.select("input.tree-find[placeholder='Find method']")).hasSize(1);
        assertThat(doc.select("select.tree-collapse option").eachText()).containsExactly("1%", "5%", "10%");
        assertThat(doc.select("select.tree-collapse option[selected]").eachText()).containsExactly("5%");
        assertThat(doc.select("button.tree-expand").text()).isEqualTo("Expand all");
        assertThat(doc.select("[data-tree]")).hasSize(1);
    }

    @Test
    void aSpanWithoutPayloadOrWithACorruptOneShowsAnErrorInTheBodyOnly() throws Exception {
        String trace = "00feed00feed00feed00feed00feed00";
        store.add(new Span(trace, 1, 0, "http", DemoData.T0.toEpochMilli(), 1_000_000, 1, 1, 0, false, "a.B", "c",
                java.util.Map.of(), null, null));
        store.add(new Span(trace, 2, 1, "http", DemoData.T0.toEpochMilli(), 1_000_000, 1, 1, 0, false, "a.B", "c",
                java.util.Map.of(), null, new com.jitlogic.zico.collector.CborPayload(new byte[] {1, 2, 3},
                        new byte[] {4})));

        for (String span : List.of(Span.hex(1), Span.hex(2))) {
            for (String tab : List.of("tree", "stats")) {
                Document doc = pane(url(trace, span, "tab=" + tab));
                assertThat(doc.select(".detail-head")).hasSize(1);
                assertThat(doc.select(".tabs a.tab")).hasSize(4);
                assertThat(only(doc, ".detail-body > .err").text()).startsWith("Call Tree unavailable — ");
            }
        }
        assertThat(only(pane(url(trace, Span.hex(1), "tab=tree")), ".detail-body > .err").text())
                .contains("has no payload");
    }

    // --- Stats tab

    @Test
    void statsListsMethodsByTotalWithAverages() throws Exception {
        Document doc = pane(url(DemoData.TREE_TRACE, TREE, "tab=stats"));

        List<Element> rows = doc.select("table.stats tbody tr");
        assertThat(rows).hasSize(12); // 21 Method Calls, Audit.line 10 times
        Element line = rows.stream().filter(r -> r.select("td").get(4).text().equals("com.example.tree.Audit.line()"))
                .findFirst().orElseThrow();
        assertThat(line.select("td").eachText()).containsExactly("10", "30 ms", "3.0 ms", "3.0 ms",
                "com.example.tree.Audit.line()");
        assertThat(doc.select("a.tab[aria-selected=true]").eachText()).containsExactly("Stats");

        List<Long> totals = rows.stream().map(r -> millis(r.select("td").get(1).text())).toList();
        assertThat(totals).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(rows.get(0).select("td").get(4).text()).isEqualTo("com.example.tree.TreeController.handle()");
        assertThat(doc.select("th[aria-sort=descending]").text()).isEqualTo("Total");
    }

    private static long millis(String duration) {
        String[] p = duration.split(" ");
        double v = Double.parseDouble(p[0]);
        return Math.round(p[1].equals("s") ? v * 1000 : v);
    }

    @Test
    void statsSortByCallsPutsTheMostCalledMethodFirstAndHeadersReload() throws Exception {
        Document doc = pane(url(DemoData.TREE_TRACE, TREE, "a.component=spring&tab=stats&sort=calls"));

        List<Element> rows = doc.select("table.stats tbody tr");
        assertThat(rows.get(0).select("td").get(0).text()).isEqualTo("10");
        assertThat(rows.get(0).select("td").get(4).text()).isEqualTo("com.example.tree.Audit.line()");
        assertThat(rows.stream().map(r -> Integer.parseInt(r.select("td").get(0).text())).toList())
                .isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(doc.select("th[aria-sort=descending]").text()).isEqualTo("Calls");

        Elements heads = doc.select("table.stats thead a");
        assertThat(heads.eachText()).containsExactly("Calls", "Total", "Avg", "Max");
        for (Element a : heads) {
            String key = a.text().toLowerCase();
            assertThat(a.attr("hx-get")).isEqualTo(
                    "/ui/detail/" + DemoData.TREE_TRACE + "/" + TREE + "?a.component=spring&tab=stats&sort=" + key);
            assertThat(a.attr("href")).isEqualTo(a.attr("hx-get"));
            assertThat(a.attr("hx-target")).isEqualTo("#detail");
            assertThat(a.attr("hx-push-url")).isEqualTo("false");
        }
    }

    @Test
    void statsShowMethodsWithErrorsInTheErrorColourAndTheirCountAsTitle() throws Exception {
        Document doc = pane(url(DemoData.TREE_TRACE, TREE, "tab=stats"));

        Elements failing = doc.select("table.stats td.err");
        assertThat(failing.eachText()).containsExactlyInAnyOrder("com.example.tree.Shard.read()",
                "com.example.tree.Disk.seek()");
        assertThat(failing).allMatch(td -> td.attr("title").equals("1 errors"));
    }

    @Test
    void anUnknownSortIsTotal() throws Exception {
        Document doc = pane(url(DemoData.TREE_TRACE, TREE, "tab=stats&sort=bogus"));

        assertThat(doc.select("th[aria-sort=descending]").text()).isEqualTo("Total");
    }

    // --- Trace tab

    @Test
    void traceTabListsTheSpanTreeWithTheCurrentSpanSelectedAndTheOthersAsLinks() throws Exception {
        String child = Span.hex(DemoData.DIST_CHILD_SPAN);
        Document doc = pane(url(DemoData.DIST_TRACE, child, "a.component=http&tab=trace"));

        assertThat(only(doc, ".trace-head").text())
                .isEqualTo("trace " + DemoData.DIST_TRACE + " · 2 services · 4 spans");
        List<Element> rows = doc.select(".trace-rows > .trow");
        assertThat(rows).hasSize(4);
        assertThat(rows.stream().map(r -> r.attr("data-pad")).toList()).containsExactly("0", "16", "32", "16");
        assertThat(rows.stream().map(r -> r.selectFirst(".tdesc").text()).toList()).containsExactly(
                view(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN).description(),
                view(DemoData.DIST_TRACE, DemoData.DIST_CHILD_SPAN).description(),
                view(DemoData.DIST_TRACE, DemoData.DIST_DB_SPAN).description(),
                view(DemoData.DIST_TRACE, DemoData.DIST_CHILD2_SPAN).description());
        assertThat(rows.stream().map(r -> r.selectFirst(".ts").text()).toList())
                .containsExactly("frontend", "backend", "backend", "backend");

        assertThat(rows.get(1).hasClass("cur")).isTrue();
        assertThat(rows.get(1).tagName()).isEqualTo("div");
        assertThat(doc.select(".trow.cur")).hasSize(1);
        SpanQueryParams params = SpanQueryParams.EMPTY.withAttr("component", "http");
        for (int i : new int[] {0, 2, 3}) {
            Element a = rows.get(i);
            String span = new String[] {DIST_ROOT, child, Span.hex(DemoData.DIST_DB_SPAN),
                Span.hex(DemoData.DIST_CHILD2_SPAN)}[i];
            assertThat(a.tagName()).isEqualTo("a");
            assertThat(a.attr("href")).isEqualTo(URLS.selectUrl(params, DemoData.DIST_TRACE, span, "trace"));
            assertThat(a.attr("hx-push-url")).isEqualTo(a.attr("href"));
            assertThat(a.attr("hx-get")).isEqualTo(URLS.detailUrl(params, DemoData.DIST_TRACE, span, "trace"));
            assertThat(a.attr("hx-target")).isEqualTo("#detail");
        }
        assertThat(doc.select("tr[data-sel]")).isEmpty();
    }

    @Test
    void traceTabOfASingleSpanTraceHasOneServiceAndOneSpan() throws Exception {
        Document doc = pane(url(DemoData.TREE_TRACE, TREE, "tab=trace"));

        assertThat(only(doc, ".trace-head").text()).isEqualTo("trace " + DemoData.TREE_TRACE + " · 1 services · 1 spans");
        assertThat(doc.select(".trace-rows .trow")).hasSize(1);
    }

    @Test
    void everyRequestOfATabForTheDetailPaneReplacesTheOlderOne() throws Exception {
        for (String tab : List.of("span", "tree", "stats", "trace")) {
            Document doc = pane(url(DemoData.DIST_TRACE, DIST_ROOT, "tab=" + tab));

            ConsolePageTest.assertDetailRequestsReplaceEachOther(doc);
            assertThat(doc.select("a.tab[hx-sync]")).as(tab).hasSize(4);
            assertThat(doc.select("table.stats thead a[hx-sync]")).as(tab).hasSize(tab.equals("stats") ? 4 : 0);
            assertThat(doc.select("a.trow[hx-sync]")).as(tab).hasSize(tab.equals("trace") ? 3 : 0);
        }
    }

    // --- not found, malformed

    @Test
    void anUnknownSpanIsNotFoundButStillAPane() throws Exception {
        Document doc = pane(url(DemoData.DIST_TRACE, "deadbeef", "tab=tree"));

        assertThat(only(doc, ".detail-head .desc").text())
                .isEqualTo("Span 00000000deadbeef not found — it may have been dropped from the Store");
        assertThat(doc.select("button[data-close-detail]")).hasSize(1);
        assertThat(doc.select(".tabs")).isEmpty();
    }

    @Test
    void aMalformedIdIsABadRequestWithOneErrorLine() throws Exception {
        MockHttpServletResponse badSpan = call(url(DemoData.DIST_TRACE, "xyz", ""));
        MockHttpServletResponse badTrace = call(url("123", DIST_ROOT, ""));
        MockHttpServletResponse badQuery = call(url(DemoData.DIST_TRACE, DIST_ROOT, "min=soon"));

        for (MockHttpServletResponse r : List.of(badSpan, badTrace, badQuery)) {
            assertThat(r.getStatus()).isEqualTo(400);
            Document doc = Jsoup.parse(r.getContentAsString());
            assertThat(doc.select(".detail > .err")).hasSize(1);
        }
        assertThat(Jsoup.parse(badSpan.getContentAsString()).select(".err").text()).contains("invalid span ID 'xyz'");
        assertThat(Jsoup.parse(badTrace.getContentAsString()).select(".err").text())
                .contains("invalid trace ID '123'");
    }

    // --- metrics

    @Test
    void everyTabIsTimedUnderTheUiChannel() throws Exception {
        for (String tab : List.of("span", "tree", "stats", "trace")) {
            pane(url(DemoData.DIST_TRACE, DIST_ROOT, "tab=" + tab));
        }

        String metrics = call("/actuator/prometheus").getContentAsString();
        List<String> counts = metrics.lines().filter(l -> l.startsWith("zico_user_seconds_count")).toList();
        for (String tab : List.of("ui-span", "ui-tree", "ui-stats", "ui-trace")) {
            assertThat(counts).as(tab)
                    .anyMatch(l -> l.contains("channel=\"ui\"") && l.contains("action=\"" + tab + "\""));
        }
    }
}
