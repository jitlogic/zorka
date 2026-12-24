package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SpringDataRepositoryUnitTest extends SpringDataTestBase {

    private static boolean within(TraceRecord ancestor, TraceRecord record) {
        for (TraceRecord child : ancestor.getChildren() != null ? ancestor.getChildren()
            : Collections.<TraceRecord>emptyList()) {
            if (child == record || within(child, record)) {
                return true;
            }
        }
        return false;
    }

    private void assertRepository(TraceRecord span, String name, String method, String kind) {
        assertEquals("db", type(span));
        assertEquals(name, attr(span, NAME));
        assertEquals(method, attr(span, METHOD));
        assertEquals(kind, attr(span, KIND));
        assertEquals("com.example.springdataapp." + name + "." + method, attr(span, "code.function.name"));
        assertNull(attr(span, "db.system.name"));
    }

    @Test
    public void aSyncCallIsOneSpanAroundItsStatements() {
        start();
        Object ret = repository("findById", null, sql(1));
        assertEquals(1, ((List<?>) ret).size());

        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        TraceRecord jdbc = spans.get(0);
        TraceRecord repository = spans.get(1);
        assertRepository(repository, "ItemRepository", "findById", "fragment");
        assertEquals("postgresql", attr(jdbc, "db.system.name"));
        assertTrue("the JDBC Span is below the repository Span", within(repository, jdbc));
        assertEquals("ItemRepository", attr(jdbc, NAME));
        assertEquals("findById", attr(jdbc, METHOD));
        assertEquals(1, value(REPOSITORY_COUNT, "spring_data_repository_name=\"ItemRepository\"",
            "spring_data_repository_method=\"findById\""), 0);
        assertEquals("1", f.zabbix("spring.data.repository.calls[ItemRepository,findById]").toString());
        assertNoStateLeft();
        assertNoSpyErrors();
    }

    @Test
    public void theStatementsOfACallAreCounted() {
        start();
        repository("findByName", "PartTreeJpaQuery", sql(3));
        List<TraceRecord> spans = spans();
        assertEquals(4, spans.size());
        assertEquals(3, ((Number) attr(spans.get(3), STATEMENTS)).intValue());

        repository("findByName", "PartTreeJpaQuery", () -> null);
        assertNull(attr(span(), STATEMENTS));
    }

    @Test
    public void theKindOfAQueryMethodIsThatOfItsQuery() {
        start();
        String[][] kinds = {{"PartTreeJpaQuery", "derived"}, {"SimpleJpaQuery", "declared"},
            {"StringBasedJdbcQuery", "declared"}, {"NativeJpaQuery", "native"}, {"NamedQuery", "named"},
            {"StoredProcedureJpaQuery", "procedure"}, {"ElasticsearchStringQuery", "other"}};
        for (String[] kind : kinds) {
            assertEquals("r", repository("findByName", kind[0], () -> "r"));
            assertRepository(span(), "ItemRepository", "findByName", kind[1]);
        }
        assertNoStateLeft();
        assertNoSpyErrors();
    }

    @Test
    public void anExceptionMarksTheSpanAndReachesTheCaller() {
        start();
        for (String query : new String[]{null, "SimpleJpaQuery"}) {
            IllegalStateException failure = new IllegalStateException("application");
            try {
                repository("findByName", query, () -> {
                    sql(2).call();
                    throw failure;
                });
                fail("no exception");
            } catch (IllegalStateException e) {
                assertSame(failure, e);
            }
            TraceRecord span = spans().get(2);
            assertRepository(span, "ItemRepository", "findByName", query == null ? "fragment" : "declared");
            assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
            assertTrue(span.getMarker().hasFlag(TraceMarker.ERROR_MARK));
            assertEquals(2, ((Number) attr(span, STATEMENTS)).intValue());
            assertNoStateLeft();
        }
        assertEquals(2, value(REPOSITORY_COUNT, "error_type=\"java.lang.IllegalStateException\""), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aCallInsideACallIsASpanOfItsOwn() {
        start();
        repository("findByName", "SimpleJpaQuery", () -> {
            sql(1).call();
            repository("findByItem", "PartTreeJpaQuery", sql(1));
            return sql(1).call();
        });
        List<TraceRecord> spans = spans();
        assertEquals(5, spans.size());
        TraceRecord inner = spans.get(2);
        TraceRecord outer = spans.get(4);
        assertRepository(inner, "OrderRepository", "findByItem", "derived");
        assertRepository(outer, "ItemRepository", "findByName", "declared");
        assertTrue(within(outer, inner));
        assertEquals(Arrays.<Object>asList("ItemRepository", "OrderRepository", "ItemRepository"),
            Arrays.asList(attr(spans.get(0), NAME), attr(spans.get(1), NAME), attr(spans.get(3), NAME)));
        assertEquals(1, ((Number) attr(inner, STATEMENTS)).intValue());
        assertEquals(3, ((Number) attr(outer, STATEMENTS)).intValue());
        assertNoStateLeft();
    }

    @Test
    public void aNestedCallDoesNotTakeTheKindOfTheCallAroundIt() {
        start();
        // a fragment runs a query object by itself: it stays a fragment
        repository("findById", null, () -> app.call(APP, "query", "SimpleJpaQuery", sql(1)));
        assertRepository(spans().get(1), "ItemRepository", "findById", "fragment");

        // and a fragment called by a query leaves the kind of the query
        repository("findByName", "NamedQuery", () -> repository("findById", null, () -> null));
        List<TraceRecord> spans = spans();
        assertRepository(spans.get(0), "ItemRepository", "findById", "fragment");
        assertRepository(spans.get(1), "ItemRepository", "findByName", "named");
    }

    @Test
    public void aReactiveCallLeavesNothing() {
        start();
        for (String method : new String[]{"findLater", "findSuspended"}) {
            for (String query : new String[]{null, "PartTreeJpaQuery"}) {
                traced(() -> repository(method, query, () -> {
                    assertNull(f.module(SpringDataModule.class).probes.openCallOfThread());
                    return sql(1).call();
                }));
                List<TraceRecord> spans = spans();
                assertEquals(method, 2, spans.size());
                assertNull("no context frame", attr(spans.get(0), NAME));
                TraceRecord outer = spans.get(1);
                assertEquals("outer", type(outer));
                assertNull("the Span around it keeps its attributes", attr(outer, KIND));
                assertNull(attr(outer, NAME));
            }
        }
        assertEquals(0, value(REPOSITORY_COUNT), 0);
        assertNoStateLeft();
        assertNoSpyErrors();
    }

    @Test
    public void aStreamIsASyncCall() {
        start();
        assertTrue(repository("streamAll", "SimpleJpaQuery", () -> Stream.of(1)) instanceof Stream);
        assertRepository(span(), "ItemRepository", "streamAll", "declared");
    }

    @Test
    public void aQueryOutsideARepositoryCallMarksNoSpan() {
        start();
        traced(() -> app.call(APP, "query", "PartTreeJpaQuery", (java.util.concurrent.Callable<?>) () -> null));
        TraceRecord outer = span();
        assertEquals("outer", type(outer));
        assertNull(attr(outer, KIND));
    }

    @Test
    public void withoutTracingTheCallsAreStillCounted() {
        startWithoutTracing();
        assertFalse(probes().contains("SD_QUERY_KIND"));
        repository("findById", null, sql(1));
        repository("findLater", null, sql(1));
        assertEquals("1", f.zabbix("spring.data.repository.calls[ItemRepository,findById]").toString());
        assertEquals(0, spans().size());
        assertNoSpyErrors();
    }

    @Test
    public void theSwitchOfTheGroupRegistersNothing() {
        start("spring.data.instrument", "no");
        assertEquals(Collections.emptyList(), probes());
        repository("findById", null, () -> null);
        assertEquals(0, spans().size());
    }
}
