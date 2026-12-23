package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** {@code CB_SPRING_DATA}: the template operation on the Spans of its requests. */
public class CouchbaseTemplateUnitTest extends CouchbaseTestBase {

    @Before
    public void startAgent() {
        start();
    }

    private void get() {
        exchange(call("kv", "get", "travel"), "SUCCESS");
    }

    private void template(String operation, Runnable sdkCalls) {
        call("template", operation, sdkCalls);
    }

    /** {@code spring.data.operation} of every Span so far. */
    private List<Object> operations() {
        List<Object> ret = new ArrayList<Object>();
        for (TraceRecord span : spans()) {
            ret.add(attr(span, "spring.data.operation"));
        }
        return ret;
    }

    @Test
    public void requestsInsideATemplateCallHaveItsOperationAndOthersNone() {
        get();
        template("findById", this::get);
        get();
        template("upsertById", () -> {
            get();
            get();
        });
        get();
        assertEquals(Arrays.asList(null, "findById", null, "upsertById", "upsertById", null), operations());
        assertNoSpyErrors();
    }

    @Test
    public void aNestedCallKeepsTheOuterOperation() {
        template("upsertById", () -> {
            template("findById", this::get);
            get();
        });
        get();
        assertEquals(Arrays.asList("upsertById", "upsertById", null), operations());
    }

    @Test
    public void aCallThatThrowsLeavesNoOperationBehind() {
        RuntimeException error = new IllegalStateException("application");
        try {
            template("findById", () -> {
                throw error;
            });
            fail("not thrown");
        } catch (IllegalStateException e) {
            assertSame(error, e);
        }
        get();
        assertEquals(Arrays.asList((Object) null), operations());
    }

    @Test
    public void aRequestSentOnAnotherThreadHasNoOperation() {
        template("findById", () -> {
            Object get = call("kv", "get", "travel");
            call("resend", get);
            call("succeed", get, "SUCCESS");
        });
        assertEquals(Arrays.asList((Object) null), operations());
    }
}
