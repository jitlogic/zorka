package com.jitlogic.zico.app.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.jitlogic.zico.app.DemoData;
import com.jitlogic.zico.collector.AgentSessions;
import com.jitlogic.zico.collector.AgentSessionsConfig;
import com.jitlogic.zico.collector.Span;
import com.jitlogic.zico.collector.SpanPage;
import com.jitlogic.zico.collector.SpanQuery;
import com.jitlogic.zico.collector.StoreStatus;
import com.jitlogic.zico.collector.TraceStore;
import com.jitlogic.zico.collector.memory.MemoryStore;
import com.jitlogic.zico.collector.memory.MemoryStoreConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SpanViewsTest {

    static final CountingStore STORE = new CountingStore(new MemoryStore(new MemoryStoreConfig(64L << 20)));

    final SpanViews views = new SpanViews(new UiProperties(null, null, null), STORE);

    @BeforeAll
    static void loadDemoData() {
        DemoData.load(new AgentSessions(STORE, new AgentSessionsConfig(Duration.ofMinutes(15)), Clock.systemUTC()));
    }

    @BeforeEach
    void resetCounter() {
        STORE.spanCountsCalls = 0;
    }

    private static Span only(String traceId, long spanId) {
        return STORE.search(SpanQuery.builder().traceId(traceId).spanId(spanId).build()).spans().get(0);
    }

    private static Span only(String traceId) {
        return STORE.search(SpanQuery.builder().traceId(traceId).build()).spans().get(0);
    }

    private static Span span(String klass, String method, long tstamp, long durationNs, Map<String, String> attrs) {
        return new Span("0123456789abcdef0123456789abcdef", 1, 0, "http", tstamp, durationNs, 1, 1, 0, false, klass,
                method, attrs, null, null);
    }

    // --- description and icon

    @Test
    void descriptionIsTheRenderAttributeOfTheMatchingTraceType() {
        SpanView v = views.of(only(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN));

        assertThat(v.description()).isEqualTo("/shop/checkout");
        assertThat(v.icon()).isEqualTo("http");
        assertThat(v.component()).isEqualTo("http");
        assertThat(v.service()).isEqualTo("frontend");
    }

    @Test
    void renderAttributeOfOtherTraceTypes() {
        assertThat(views.of(only(DemoData.DIST_TRACE, DemoData.DIST_DB_SPAN)).description())
                .isEqualTo("insert into orders values (?, ?)");
        assertThat(views.of(only(DemoData.SPRING_TRACE)).description()).isEqualTo("GET /orders");
        assertThat(views.of(only(DemoData.JOB_TRACE)).description()).isEqualTo("ReportJob.run");
        assertThat(views.of(only(DemoData.JOB_TRACE)).icon()).isEqualTo("job");
    }

    @Test
    void theFirstRenderAttributeTheSpanHasDescribesIt() {
        assertThat(views.of(span("A", "b", 0, 0, Map.of("component", "http", "url.full", "http://h/x"))).description())
                .isEqualTo("http://h/x");
        assertThat(views.of(span("A", "b", 0, 0,
                Map.of("component", "http", "url.full", "http://h/x", "url.path", "/x"))).description())
                .isEqualTo("/x");
        assertThat(views.of(span("A", "b", 0, 0, Map.of("component", "db", "db.operation.name", "INSERT")))
                .description()).isEqualTo("INSERT");
    }

    @Test
    void anAppSpanIsDescribedByItsOperationElseByTheFunctionName() {
        SpanView v = views.of(span("com.example.A", "run", 0, 0,
                Map.of("component", "app", "app.operation", "place order", "code.function.name", "A.run")));

        assertThat(v.description()).isEqualTo("place order");
        assertThat(v.icon()).isEqualTo("app");
        assertThat(views.of(span("com.example.A", "run", 0, 0,
                Map.of("component", "app", "code.function.name", "A.run"))).description()).isEqualTo("A.run");
    }

    @Test
    void aRepositorySpanIsDescribedByItsQueryTextElseByItsOperationElseByItsFunctionName() {
        String invoker = "org.springframework.data.repository.core.support.RepositoryMethodInvoker";
        Map<String, String> repo = Map.of("component", "db", "spring.data.repository.name", "OrderRepository",
                "spring.data.repository.method", "findByStatus", "code.function.name", "OrderRepository.findByStatus");

        SpanView v = views.of(span(invoker, "invoke", 0, 0, repo));

        assertThat(v.description()).isEqualTo("OrderRepository.findByStatus");
        assertThat(v.icon()).isEqualTo("db");
        assertThat(views.of(span(invoker, "invoke", 0, 0, Map.of("component", "db", "spring.data.repository.name",
                "OrderRepository", "spring.data.repository.method", "findByStatus", "code.function.name",
                "OrderRepository.findByStatus", "db.operation.name", "SELECT"))).description()).isEqualTo("SELECT");
        assertThat(views.of(span(invoker, "invoke", 0, 0, Map.of("component", "db", "spring.data.repository.name",
                "OrderRepository", "spring.data.repository.method", "findByStatus", "code.function.name",
                "OrderRepository.findByStatus", "db.operation.name", "SELECT", "db.query.text",
                "select * from orders"))).description()).isEqualTo("select * from orders");
    }

    @Test
    void aSpanOfAnotherTypeFallsBackToItsOperation() {
        assertThat(views.of(span("A", "b", 0, 0, Map.of("component", "job", "app.operation", "nightly report")))
                .description()).isEqualTo("nightly report");
        assertThat(views.of(span("A", "b", 0, 0,
                Map.of("component", "job", "job.name", "ReportJob.run", "app.operation", "nightly report")))
                .description()).isEqualTo("ReportJob.run");
    }

    @Test
    void withoutComponentTheDescriptionIsClassAndMethod() {
        SpanView v = views.of(only(DemoData.PLAIN_TRACE));

        assertThat(v.description()).isEqualTo("com.example.web.HealthCheck.ping()");
        assertThat(v.icon()).isEqualTo("default");
        assertThat(v.component()).isNull();
    }

    @Test
    void matchingTypeWithoutItsRenderAttributeFallsBackButKeepsTheIcon() {
        SpanView v = views.of(span("com.example.A", "run", 0, 0, Map.of("component", "db")));

        assertThat(v.description()).isEqualTo("com.example.A.run()");
        assertThat(v.icon()).isEqualTo("db");
    }

    @Test
    void withoutClassOrMethodTheDescriptionIsCallMethod() {
        assertThat(views.of(span(null, null, 0, 0, Map.of("call.method", "Job.fire"))).description())
                .isEqualTo("Job.fire");
        assertThat(views.of(span("com.example.A", null, 0, 0, Map.of("call.method", "Job.fire"))).description())
                .isEqualTo("Job.fire");
    }

    @Test
    void otherwiseTheDescriptionIsTheTraceTime() {
        long t = Instant.parse("2026-12-17T14:03:07.250Z").toEpochMilli();

        assertThat(views.of(span(null, null, t, 0, Map.of())).description())
                .isEqualTo("TRACE@(2026-12-17T14:03:07.250Z)");
    }

    @Test
    void unknownComponentGetsTheDefaultIcon() {
        SpanView v = views.of(span("A", "b", 0, 0, Map.of("component", "kafka", "local.service", "x")));

        assertThat(v.icon()).isEqualTo("default");
        assertThat(v.component()).isEqualTo("kafka");
        assertThat(v.service()).isEqualTo("x");
    }

    @Test
    void serviceIsEmptyWithoutLocalService() {
        assertThat(views.of(span("A", "b", 0, 0, Map.of())).service()).isEmpty();
    }

    // --- fields

    @Test
    void idsTimeAndDuration() {
        SpanView v = views.of(only(DemoData.DIST_TRACE, DemoData.DIST_CHILD_SPAN));

        assertThat(v.traceId()).isEqualTo(DemoData.DIST_TRACE);
        assertThat(v.spanId()).isEqualTo("000000000d150002");
        assertThat(v.parentId()).isEqualTo("000000000d150001");
        assertThat(v.time()).isEqualTo(DemoData.SPECIALS.plusMillis(5));
        assertThat(v.durationNs()).isEqualTo(300_000_000L);
        assertThat(v.duration()).isEqualTo("300 ms");
        assertThat(v.traceSpans()).isZero();
    }

    @Test
    void rootSpanHasNoParentId() {
        assertThat(views.of(only(DemoData.DIST_TRACE, DemoData.DIST_ROOT_SPAN)).parentId()).isNull();
    }

    @Test
    void errorSpanCarriesItsException() {
        SpanView v = views.of(only(DemoData.ERROR_TRACE));

        assertThat(v.error()).isTrue();
        assertThat(v.errors()).isEqualTo(2);
        assertThat(v.exception().className()).isEqualTo("java.io.IOException");
    }

    @ParameterizedTest
    @CsvSource({"0, 3", "5000, 100", "60000, 100", "1, 8"})
    void barPercentIsLogScaled(long ms, int expected) {
        assertThat(views.of(span("A", "b", 0, ms * 1_000_000L, Map.of())).barPercent()).isEqualTo(expected);
    }

    @Test
    void barPercentIsAboutHalfAt70ms() {
        assertThat(views.of(span("A", "b", 0, 70_000_000L, Map.of())).barPercent()).isCloseTo(50, within(1));
    }

    // --- list

    @Test
    void onlyTheRootOfTheDistributedTraceGetsItsSpanCount() {
        List<Span> spans = STORE.search(SpanQuery.builder().limit(1000).build()).spans();

        List<SpanView> list = views.list(spans);

        assertThat(list).hasSize(DemoData.SPAN_COUNT);
        assertThat(list).filteredOn(v -> v.traceSpans() != 0).singleElement().satisfies(v -> {
            assertThat(v.spanId()).isEqualTo(Span.hex(DemoData.DIST_ROOT_SPAN));
            assertThat(v.traceSpans()).isEqualTo(4);
        });
        assertThat(STORE.spanCountsCalls).isEqualTo(1);
    }

    @Test
    void listKeepsTheOrderOfItsInput() {
        List<Span> spans = STORE.search(SpanQuery.builder().traceId(DemoData.DIST_TRACE).build()).spans();

        assertThat(views.list(spans)).extracting(SpanView::spanId)
                .containsExactlyElementsOf(spans.stream().map(s -> Span.hex(s.spanId())).toList());
        assertThat(STORE.spanCountsCalls).isEqualTo(1);
    }

    @Test
    void listWithoutRootSpansDoesNotCountSpans() {
        List<Span> spans = new ArrayList<>(List.of(only(DemoData.DIST_TRACE, DemoData.DIST_DB_SPAN)));

        assertThat(views.list(spans)).singleElement().extracting(SpanView::traceSpans).isEqualTo(0);
        assertThat(views.list(List.of())).isEmpty();
        assertThat(STORE.spanCountsCalls).isZero();
    }

    /** Delegates to a real Store and counts {@link #spanCounts} calls. */
    static final class CountingStore implements TraceStore {
        final TraceStore delegate;
        int spanCountsCalls;

        CountingStore(TraceStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public void add(Span span) {
            delegate.add(span);
        }

        @Override
        public SpanPage search(SpanQuery query) {
            return delegate.search(query);
        }

        @Override
        public Optional<Span> get(String traceId, long spanId) {
            return delegate.get(traceId, spanId);
        }

        @Override
        public Map<String, Integer> spanCounts(Collection<String> traceIds) {
            spanCountsCalls++;
            return delegate.spanCounts(traceIds);
        }

        @Override
        public SortedSet<String> attrNames() {
            return delegate.attrNames();
        }

        @Override
        public List<String> attrValues(String key, int limit) {
            return delegate.attrValues(key, limit);
        }

        @Override
        public StoreStatus status() {
            return delegate.status();
        }
    }
}
