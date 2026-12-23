package com.jitlogic.zorka.instrument.db.cassandra;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** {@code spring.data.operation}: the outermost template method a request was made in. */
public class CassandraTemplateUnitTest extends CassandraTestBase {

    /** The operation on the one Span of a template call. */
    private Object operation(String how) {
        out.clear();
        app.call(APP, "template", how);
        return attr(onlySpan(), "spring.data.operation");
    }

    private void assertNothingLeft() {
        out.clear();
        request("simple", false, "result");
        assertNull(attr(onlySpan(), "spring.data.operation"));
    }

    @Test
    public void theOuterTemplateMethodNamesTheRequest() {
        assertEquals("insert", operation("CassandraOperations.insert"));
        assertNothingLeft();
        assertEquals("insert", operation("AsyncCassandraOperations.insert"));
        assertNothingLeft();
    }

    @Test
    public void aCqlTemplateMethodNamesTheRequest() {
        assertEquals("execute", operation("CqlOperations.execute"));
        assertEquals("execute", operation("AsyncCqlOperations.execute"));
        assertNothingLeft();
    }

    @Test
    public void aTemplateMethodThatThrowsLeavesNothing() {
        try {
            app.call(APP, "template", "failing insert");
            fail("no exception");
        } catch (IllegalArgumentException e) {
            assertEquals("no CQL", e.getMessage());
        }
        assertNothingLeft();
    }

    @Test
    public void gettersAndConstructorsAreNoOperations() {
        assertNull(operation("getter"));
        assertNull(operation("constructor"));
    }
}
