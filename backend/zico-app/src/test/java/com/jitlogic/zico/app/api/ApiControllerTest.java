package com.jitlogic.zico.app.api;

import static com.jitlogic.zico.app.security.TestUsers.ALICE;
import static com.jitlogic.zico.app.security.TestUsers.ALICE_PASSWORD;
import static com.jitlogic.zico.app.security.TestUsers.BOB;
import static com.jitlogic.zico.app.security.TestUsers.BOB_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jitlogic.zico.app.security.TestUsers;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.console.DemoData;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The JSON API over the full context with security on and {@link DemoData} in its own memory Store. */
@SpringBootTest(properties = "zico.store.memory.max-size=64MB")
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(ApiControllerTest.LoadDemoData.class)
class ApiControllerTest {

    static final String PROBLEM_JSON = "application/problem+json";
    static final String ERROR_SPAN = Span.hex(DemoData.ERROR_SPAN);
    static final String UNKNOWN_TRACE = "00000000000000000000000000000abc";

    static final String SPAN_FIELDS_CSV = "traceId,spanId,parentId,ts,tsMillis,durationNs,duration,icon,component,"
            + "service,description,calls,recs,errors,error,klass,method,attrs,traceSpans";
    static final List<String> SPAN_FIELDS = List.of(SPAN_FIELDS_CSV.split(","));

    /** One request per action of the table. */
    static final Map<String, String> ACTION_PATHS = Map.of(
            "search", "/api/spans?err=1",
            "trace", "/api/traces/" + DemoData.DIST_TRACE,
            "span", "/api/traces/" + DemoData.ERROR_TRACE + "/spans/" + ERROR_SPAN,
            "tree", "/api/traces/" + DemoData.ERROR_TRACE + "/spans/" + ERROR_SPAN + "/tree",
            "stats", "/api/traces/" + DemoData.ERROR_TRACE + "/spans/" + ERROR_SPAN + "/stats",
            "attrs", "/api/attrs",
            "attr-values", "/api/attrs/component/values",
            "config", "/api/config/ui");

    static final JsonMapper JSON = JsonMapper.builder().build();

    @DynamicPropertySource
    static void users(DynamicPropertyRegistry registry) {
        TestUsers.register(registry);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class LoadDemoData {
        @Bean
        String demoDataLoaded(AgentSessions sessions) {
            DemoData.load(sessions);
            return "loaded";
        }
    }

    @Autowired
    MockMvc mvc;

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private MockHttpServletResponse asAlice(String path) throws Exception {
        return call(get(path).with(httpBasic(ALICE, ALICE_PASSWORD)));
    }

    private JsonNode json(String path) throws Exception {
        MockHttpServletResponse r = asAlice(path);
        assertThat(r.getStatus()).as(path).isEqualTo(200);
        assertThat(r.getContentType()).as(path).startsWith("application/json");
        return JSON.readTree(r.getContentAsString());
    }

    private static List<String> names(JsonNode node) {
        List<String> out = new ArrayList<>();
        node.propertyNames().forEach(out::add);
        return out;
    }

    private static List<String> texts(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.asString()));
        return out;
    }

    // --- every endpoint, authentication

    @Test
    void everyEndpointAnswers200WithBasicAnd401Without() throws Exception {
        for (String path : ACTION_PATHS.values()) {
            assertThat(asAlice(path).getStatus()).as(path).isEqualTo(200);
            assertThat(call(get(path)).getStatus()).as(path).isEqualTo(401);
        }
        assertThat(call(post("/api/admin/rotate")).getStatus()).isEqualTo(401);
    }

    // --- /api/spans

    @Test
    void spansHaveTheDocumentedFields() throws Exception {
        JsonNode page = json("/api/spans");

        assertThat(names(page)).containsExactly("spans", "offset", "limit", "more");
        assertThat(page.get("limit").asInt()).isEqualTo(50);
        assertThat(names(page.get("spans").get(0))).containsExactlyElementsOf(SPAN_FIELDS);
    }

    @Test
    void spansPageNewestFirstWithoutRepeats() throws Exception {
        JsonNode p1 = json("/api/spans?limit=50");
        JsonNode p2 = json("/api/spans?limit=50&offset=50");
        JsonNode p3 = json("/api/spans?limit=50&offset=100");

        assertThat(p1.get("spans").size()).isEqualTo(50);
        assertThat(p1.get("more").asBoolean()).isTrue();
        assertThat(p2.get("more").asBoolean()).isTrue();
        assertThat(p3.get("spans").size()).isEqualTo(DemoData.SPAN_COUNT - 100);
        assertThat(p3.get("more").asBoolean()).isFalse();
        assertThat(p3.get("offset").asInt()).isEqualTo(100);

        List<Long> times = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode p : List.of(p1, p2, p3)) {
            for (JsonNode s : p.get("spans")) {
                times.add(s.get("tsMillis").asLong());
                assertThat(ids.add(s.get("traceId").asString() + "/" + s.get("spanId").asString())).isTrue();
            }
        }
        assertThat(ids).hasSize(DemoData.SPAN_COUNT);
        assertThat(times).isSortedAccordingTo((a, b) -> Long.compare(b, a));
    }

    @Test
    void errOnlyReturnsErrorSpans() throws Exception {
        JsonNode spans = json("/api/spans?err=1&limit=1000").get("spans");

        assertThat(spans.size()).isEqualTo(7);
        spans.forEach(s -> assertThat(s.get("error").asBoolean()).isTrue());
    }

    @Test
    void rootOfTheDistributedTraceCarriesItsSpanCount() throws Exception {
        JsonNode spans = json("/api/spans?trace=" + DemoData.DIST_TRACE + "&roots=1").get("spans");

        assertThat(spans.size()).isEqualTo(1);
        assertThat(spans.get(0).get("traceSpans").asInt()).isEqualTo(4);
        assertThat(spans.get(0).get("parentId").isNull()).isTrue();
        assertThat(spans.get(0).get("description").asString()).isEqualTo("/shop/checkout");
    }

    @Test
    void attributeFilterInTheQueryString() throws Exception {
        JsonNode spans = json("/api/spans?a.local.service=frontend&a.component=http&limit=1000").get("spans");

        assertThat(spans.size()).isPositive();
        spans.forEach(s -> {
            assertThat(s.get("service").asString()).isEqualTo("frontend");
            assertThat(s.get("component").asString()).isEqualTo("http");
        });
    }

    // --- /api/traces/{id}

    @Test
    void traceIsTheSpanTreeAcrossServices() throws Exception {
        JsonNode t = json("/api/traces/" + DemoData.DIST_TRACE);

        assertThat(names(t)).containsExactly("traceId", "spanCount", "services", "truncated", "roots");
        assertThat(t.get("traceId").asString()).isEqualTo(DemoData.DIST_TRACE);
        assertThat(t.get("spanCount").asInt()).isEqualTo(4);
        assertThat(texts(t.get("services"))).containsExactly("backend", "frontend");
        assertThat(t.get("truncated").asBoolean()).isFalse();
        assertThat(t.get("roots").size()).isEqualTo(1);

        JsonNode root = t.get("roots").get(0);
        assertThat(root.get("spanId").asString()).isEqualTo(Span.hex(DemoData.DIST_ROOT_SPAN));
        assertThat(names(root)).containsAll(SPAN_FIELDS).contains("children");
        JsonNode children = root.get("children");
        assertThat(children.size()).isEqualTo(2);
        assertThat(children.get(0).get("spanId").asString()).isEqualTo(Span.hex(DemoData.DIST_CHILD_SPAN));
        assertThat(children.get(0).get("children").get(0).get("spanId").asString())
                .isEqualTo(Span.hex(DemoData.DIST_DB_SPAN));
        assertThat(children.get(1).get("spanId").asString()).isEqualTo(Span.hex(DemoData.DIST_CHILD2_SPAN));
        assertThat(children.get(1).get("children").size()).isZero();
    }

    @Test
    void traceIdIsCaseInsensitive() throws Exception {
        assertThat(json("/api/traces/" + DemoData.DIST_TRACE.toUpperCase()).get("spanCount").asInt()).isEqualTo(4);
    }

    // --- one Span

    @Test
    void spanCarriesItsExceptionWithStack() throws Exception {
        JsonNode s = json(ACTION_PATHS.get("span"));

        assertThat(names(s)).containsAll(SPAN_FIELDS).contains("exception");
        assertThat(s.get("error").asBoolean()).isTrue();
        JsonNode e = s.get("exception");
        assertThat(names(e)).containsExactly("class", "message", "stack", "cause");
        assertThat(e.get("class").asString()).isEqualTo("java.io.IOException");
        assertThat(e.get("message").asString()).isEqualTo("connection reset");
        assertThat(texts(e.get("stack"))).containsExactly("com.example.billing.Gateway.post (Gateway.java:42)");
        JsonNode cause = e.get("cause");
        assertThat(cause.get("class").asString()).isEqualTo("java.net.SocketException");
        assertThat(cause.get("message").asString()).isEqualTo("broken pipe");
        assertThat(cause.get("cause").isNull()).isTrue();
    }

    @Test
    void spanWithoutExceptionHasANullException() throws Exception {
        JsonNode s = json("/api/traces/" + DemoData.DIST_TRACE + "/spans/" + Span.hex(DemoData.DIST_ROOT_SPAN));

        assertThat(s.get("exception").isNull()).isTrue();
        assertThat(s.get("traceSpans").asInt()).isZero();
    }

    @Test
    void shortSpanIdsAreAccepted() throws Exception {
        String shortId = Long.toHexString(DemoData.ERROR_SPAN);

        assertThat(json("/api/traces/" + DemoData.ERROR_TRACE + "/spans/" + shortId).get("spanId").asString())
                .isEqualTo(ERROR_SPAN);
    }

    @Test
    void treeIsTheCallTreeWithExceptionsAndCauses() throws Exception {
        JsonNode root = json(ACTION_PATHS.get("tree"));

        assertThat(names(root)).containsExactly("method", "durationNs", "offsetNs", "error", "attrs", "exception",
                "children");
        assertThat(root.get("method").asString()).isEqualTo("com.example.billing.PaymentService.charge()");
        assertThat(root.get("durationNs").asLong()).isEqualTo(1_500_000_000L);
        assertThat(root.get("error").asBoolean()).isTrue();
        assertThat(root.get("attrs").get("url.path").asString()).isEqualTo("/billing/charge");
        assertThat(root.get("exception").get("class").asString()).isEqualTo("java.io.IOException");
        assertThat(root.get("exception").get("cause").get("class").asString()).isEqualTo("java.net.SocketException");
        JsonNode child = root.get("children").get(0);
        assertThat(child.get("method").asString()).isEqualTo("com.example.billing.Gateway.post()");
        assertThat(child.get("offsetNs").asLong()).isEqualTo(1_000_000L);
        assertThat(child.get("exception").get("class").asString()).isEqualTo("java.net.SocketException");
        assertThat(child.get("exception").get("stack").get(0).asString())
                .isEqualTo("java.net.Socket.write (Socket.java:1201)");
        assertThat(child.get("exception").get("cause").isNull()).isTrue();
        assertThat(child.get("children").size()).isZero();
    }

    @Test
    void statsAreSortedByTotalTimeDescending() throws Exception {
        JsonNode stats = json(ACTION_PATHS.get("stats"));

        assertThat(stats.size()).isEqualTo(2);
        assertThat(names(stats.get(0))).containsExactly("method", "calls", "errors", "totalNs", "minNs", "maxNs",
                "avgNs");
        assertThat(stats.get(0).get("method").asString()).isEqualTo("com.example.billing.PaymentService.charge()");
        assertThat(stats.get(0).get("totalNs").asLong()).isEqualTo(1_500_000_000L);
        assertThat(stats.get(1).get("method").asString()).isEqualTo("com.example.billing.Gateway.post()");
        assertThat(stats.get(1).get("totalNs").asLong()).isEqualTo(1_400_000_000L);
        assertThat(stats.get(1).get("calls").asInt()).isEqualTo(1);
    }

    // --- errors

    @Test
    void unknownIdsGive404ProblemDetails() throws Exception {
        for (String path : List.of("/api/traces/" + UNKNOWN_TRACE,
                "/api/traces/" + UNKNOWN_TRACE + "/spans/1",
                "/api/traces/" + DemoData.ERROR_TRACE + "/spans/abc",
                "/api/traces/" + DemoData.ERROR_TRACE + "/spans/abc/tree",
                "/api/traces/" + DemoData.ERROR_TRACE + "/spans/abc/stats")) {
            MockHttpServletResponse r = asAlice(path);

            assertThat(r.getStatus()).as(path).isEqualTo(404);
            assertThat(r.getContentType()).as(path).startsWith(PROBLEM_JSON);
        }
    }

    @Test
    void badMinGives400NamingTheParam() throws Exception {
        MockHttpServletResponse r = asAlice("/api/spans?min=x");

        assertThat(r.getStatus()).isEqualTo(400);
        assertThat(r.getContentType()).startsWith(PROBLEM_JSON);
        JsonNode p = JSON.readTree(r.getContentAsString());
        assertThat(p.get("status").asInt()).isEqualTo(400);
        assertThat(p.get("detail").asString()).isEqualTo("min: invalid duration 'x'");
    }

    @Test
    void badPathIdsAndLimitsGive400() throws Exception {
        for (String path : List.of("/api/traces/xyz", "/api/traces/" + DemoData.ERROR_TRACE + "/spans/xyz",
                "/api/spans?limit=1001", "/api/attrs/component/values?limit=0",
                "/api/attrs/component/values?limit=10001")) {
            MockHttpServletResponse r = asAlice(path);

            assertThat(r.getStatus()).as(path).isEqualTo(400);
            assertThat(r.getContentType()).as(path).startsWith(PROBLEM_JSON);
        }
    }

    // --- attributes and config

    @Test
    void attrsListsAllAttributeNamesSorted() throws Exception {
        List<String> attrs = texts(json("/api/attrs"));

        assertThat(attrs).contains("component", "local.service", "url.path", "db.query.text", "call.method");
        assertThat(attrs).isSorted();
    }

    @Test
    void attrValuesReturnsAllComponentsUpToTheLimit() throws Exception {
        List<String> values = texts(json("/api/attrs/component/values?limit=500"));

        assertThat(values).hasSizeGreaterThan(10).containsExactlyInAnyOrderElementsOf(DemoData.COMPONENTS);
        assertThat(values).isSorted();
        assertThat(texts(json("/api/attrs/component/values?limit=3"))).hasSize(3);
        assertThat(texts(json("/api/attrs/local.service/values"))).containsExactly("audit", "backend", "frontend");
    }

    @Test
    void configUiReturnsTheDefaults() throws Exception {
        JsonNode c = json("/api/config/ui");

        assertThat(names(c)).containsExactly("pageSize", "filterDefs", "traceTypes");
        assertThat(c.get("pageSize").asInt()).isEqualTo(50);
        assertThat(c.get("filterDefs").size()).isEqualTo(2);
        assertThat(c.get("filterDefs").get(1).get("attr").asString()).isEqualTo("local.service");
        assertThat(c.get("filterDefs").get(1).get("description").asString()).isEqualTo("Service");
        assertThat(names(c.get("traceTypes")))
                .containsExactly("http", "db", "messaging", "rpc", "graphql", "websocket", "job", "async",
                        "integration", "mail", "startup", "spring", "breaker", "app");
        JsonNode db = c.get("traceTypes").get("db");
        assertThat(names(db)).containsExactly("component", "render", "icon");
        assertThat(db.get("render").isArray()).isTrue();
        assertThat(texts(db.get("render")))
                .containsExactly("db.query.text", "db.operation.name", "code.function.name", "app.operation");
    }

    // --- admin

    @Test
    void rotateNeedsAdminAndTheMemoryStoreCannotRotate() throws Exception {
        assertThat(call(post("/api/admin/rotate").with(httpBasic(ALICE, ALICE_PASSWORD))).getStatus()).isEqualTo(403);

        MockHttpServletResponse r = call(post("/api/admin/rotate").with(httpBasic(BOB, BOB_PASSWORD)));

        assertThat(r.getStatus()).isEqualTo(409);
        assertThat(r.getContentType()).startsWith(PROBLEM_JSON);
        assertThat(JSON.readTree(r.getContentAsString()).get("status").asInt()).isEqualTo(409);
    }

    // --- metrics

    @Test
    void prometheusListsTheUserTimerOfEveryAction() throws Exception {
        for (String path : ACTION_PATHS.values()) {
            asAlice(path);
        }
        call(post("/api/admin/rotate").with(httpBasic(BOB, BOB_PASSWORD)));

        MockHttpServletResponse r = call(get("/actuator/prometheus"));

        assertThat(r.getStatus()).isEqualTo(200);
        List<String> lines = r.getContentAsString().lines()
                .filter(l -> l.startsWith("zico_user_seconds_count{") && l.contains("channel=\"api\""))
                .toList();
        List<String> actions = new ArrayList<>(ACTION_PATHS.keySet());
        actions.add("rotate");
        for (String action : actions) {
            assertThat(lines).as(action).anyMatch(l -> l.contains("action=\"" + action + "\""));
        }
    }
}
