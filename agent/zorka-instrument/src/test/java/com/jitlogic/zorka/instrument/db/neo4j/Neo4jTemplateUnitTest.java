package com.jitlogic.zorka.instrument.db.neo4j;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** The queries of a method of Spring Data Neo4j's template name that method. */
public class Neo4jTemplateUnitTest extends Neo4jTestBase {

    private static final String OPERATION = "spring.data.operation";

    private static final String[] METHODS = {"count", "deleteAll", "deleteAllById", "deleteById",
        "deleteByIdWithVersion", "existsById", "findAll", "findAllById", "findById", "findOne", "save", "saveAll"};

    @Before
    public void startAgent() {
        start();
    }

    private void assertNothingLeft() {
        out.clear();
        run("auto", false, "MATCH (n) RETURN n", "success");
        assertNull(attr(only(), OPERATION));
        out.clear();
    }

    @Test
    public void everyOperationNamesItsQueries() {
        for (String method : METHODS) {
            call("template", method, false);

            List<TraceRecord> spans = spans();
            // save reads through findById first: both queries are the save's
            assertEquals(method, "save".equals(method) ? 2 : 1, spans.size());
            for (TraceRecord span : spans) {
                assertEquals(method, method, attr(span, OPERATION));
            }
            assertNothingLeft();
        }
    }

    @Test
    public void otherMethodsOfTheTemplateAreNoOperations() {
        for (String method : new String[] {"toExecutableQuery", "setBeanClassLoader"}) {
            call("template", method, false);

            assertNull(method, attr(only(), OPERATION));
            out.clear();
        }
    }

    @Test
    public void aMethodThatThrowsLeavesNothing() {
        try {
            call("template", "save", true);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertEquals("application", e.getMessage());
        }
        assertNothingLeft();
    }
}
