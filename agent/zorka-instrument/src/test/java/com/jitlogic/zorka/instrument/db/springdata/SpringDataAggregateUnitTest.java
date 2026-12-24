package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SpringDataAggregateUnitTest extends SpringDataTestBase {

    private static final String AGGREGATES = "com.example.springdataapp.AggregateScenarios";

    /** The operations of Spring Data JDBC 3.0 and those that later versions added. */
    private static final Set<String> OPERATIONS = new TreeSet<String>(Arrays.asList(
        "count", "delete", "deleteAll", "deleteAllById", "deleteById", "exists", "existsById", "findAll",
        "findAllById", "findById", "findOne", "insert", "save", "saveAll", "update",
        "deleteAllByQuery", "insertAll", "streamAll", "streamAllByIds", "updateAll", "upsert"));

    /** Runs an operation in the call of a repository. @return its Spans: those of the work and of the repository */
    private List<TraceRecord> inRepository(String signature) {
        repository("findById", null, () -> app.call(AGGREGATES, "run", signature, statement()));
        return spans();
    }

    private Runnable statement() {
        return () -> run(source, "executeUpdate()", "DELETE FROM t", 1);
    }

    private void assertAggregate(String message, TraceRecord span, String operation, String entity) {
        assertEquals(message, operation, attr(span, OPERATION));
        assertEquals(message, entity, attr(span, ENTITY));
        assertNoneBelow(span);
    }

    /** The attributes are on the Spans only, on no Method Call. */
    private void assertNoneBelow(TraceRecord record) {
        for (int i = 0; i < record.numChildren(); i++) {
            TraceRecord child = record.getChild(i);
            if (child.getMarker() == record.getMarker()) {
                assertNull(attr(child, OPERATION));
                assertNull(attr(child, ENTITY));
                assertNoneBelow(child);
            }
        }
    }

    private double count(String operation) {
        return value(AGGREGATE_COUNT, "spring_data_aggregate_operation=\"" + operation + "\"");
    }

    @Test
    @SuppressWarnings("unchecked")
    public void everyOperationIsNamedWithItsEntity() {
        start();
        Set<String> seen = new TreeSet<String>();
        for (String signature : (List<String>) app.call(AGGREGATES, "signatures")) {
            String operation = signature.split(" ")[0];
            if (operation.startsWith("get") || operation.equals("saveAll")) {
                continue;
            }
            seen.add(operation);
            List<TraceRecord> spans = inRepository(signature);
            assertEquals(signature, 2, spans.size());
            // an Iterable alone says nothing about its elements
            String entity = signature.endsWith(" Iterable") ? null : "Item";
            assertAggregate(signature, spans.get(0), operation, entity);
            assertAggregate(signature, spans.get(1), operation, entity);
        }
        seen.add("saveAll");
        assertEquals(OPERATIONS, seen);
        assertNoStateLeft();
        assertNoSpyErrors();
    }

    @Test
    public void gettersAreNoOperations() {
        start();
        for (String getter : new String[]{"getConverter", "getDataAccessStrategy", "getRowMapper Class"}) {
            assertAggregate(getter, inRepository(getter).get(0), null, null);
        }
        assertEquals(0, value(AGGREGATE_COUNT), 0);
    }

    @Test
    public void saveAllIsOneOperation() {
        start();
        repository("findById", null, () -> app.call(AGGREGATES, "saveAll", 3, statement()));
        List<TraceRecord> spans = spans();
        assertEquals(4, spans.size());
        for (TraceRecord span : spans) {
            assertAggregate("saveAll", span, "saveAll", null);
        }
        assertEquals(1, count("saveAll"), 0);
        assertEquals(0, count("save"), 0);
    }

    @Test
    public void saveAllDoesNotIterateItsArgument() {
        start();
        app.call(AGGREGATES, "run", "saveAll Iterable", statement());
        assertEquals(1, count("saveAll"), 0);
        assertNoSpyErrors();
    }

    @Test
    public void aCallHasItsMetricAndNoSpan() {
        start();
        app.call(AGGREGATES, "run", "save Object", statement());
        assertAggregate("save", span(), "save", "Item");
        app.call(AGGREGATES, "run", "findById Object Class", statement());
        assertEquals(1, value(AGGREGATE_COUNT, "spring_data_entity_name=\"Item\"",
            "spring_data_aggregate_operation=\"save\""), 0);
        assertEquals("1", f.zabbix("spring.data.aggregate.calls[Item,findById]").toString());
    }

    @Test
    public void anExceptionIsCountedAndReachesTheCaller() {
        start();
        IllegalStateException failure = new IllegalStateException("application");
        for (String signature : new String[]{"save Object", "findById Object Class"}) {
            try {
                app.call(AGGREGATES, "run", signature, (Runnable) () -> {
                    throw failure;
                });
                fail("no exception");
            } catch (IllegalStateException e) {
                assertSame(failure, e);
            }
            assertEquals(1, value(AGGREGATE_COUNT, "error_type=\"java.lang.IllegalStateException\"",
                "spring_data_aggregate_operation=\"" + signature.split(" ")[0] + "\""), 0);
            assertNoStateLeft();
        }
        assertNoSpyErrors();
    }

    @Test
    public void withoutTracingTheOperationsAreStillCounted() {
        startWithoutTracing();
        app.call(AGGREGATES, "run", "save Object", statement());
        app.call(AGGREGATES, "run", "findById Object Class", statement());
        assertEquals(1, count("save"), 0);
        assertEquals(1, count("findById"), 0);
        assertTrue(spans().isEmpty());
        assertNoSpyErrors();
    }
}
