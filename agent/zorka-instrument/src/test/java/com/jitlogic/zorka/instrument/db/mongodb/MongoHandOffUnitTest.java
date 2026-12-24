package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** A reactive command is sent from the pool's threads, and stays in the trace of the request that made it. */
public class MongoHandOffUnitTest extends MongoTestBase {

    private void request(boolean open) {
        traceRequests("request");
        app.call(APP, "request", open);
    }

    private static DTraceContext ctx(TraceRecord r) {
        assertNotNull(r.getMarker().getDstate());
        return r.getMarker().getDstate();
    }

    private List<TraceRecord> ofType(String traceType) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        synchronized (out) {
            for (TraceRecord r : out) {
                if (traceType.equals(f.symbols().symbolName(r.getMarker().getTraceId()))) {
                    ret.add(r);
                }
            }
        }
        return ret;
    }

    private void assertBelowTheRequest(TraceRecord span) {
        assertEquals(1, ofType("http").size());
        TraceRecord request = ofType("http").get(0);
        assertEquals(ctx(request).getTraceIdHex(), ctx(span).getTraceIdHex());
        long parent = ctx(span).getParentId();
        for (int i = 0; i < 3 && parent != ctx(request).getSpanId(); i++) {
            for (TraceRecord async : ofType("async")) {
                if (ctx(async).getSpanId() == parent) {
                    parent = ctx(async).getParentId();
                    break;
                }
            }
        }
        assertEquals("no chain of async Spans up to the request", ctx(request).getSpanId(), parent);
    }

    @Test
    public void commandsOnAnOpenConnectionAreInTheRequestsTrace() {
        request(true);

        assertEquals(2, spans().size());
        assertBelowTheRequest(spans().get(0));
        assertBelowTheRequest(spans().get(1));
        assertEquals(1, ofType("async").size());
        assertNotNull(attr(ofType("async").get(0), "async.queue.wait"));
    }

    @Test
    public void theFirstCommandOnANewConnectionIsInTheRequestsTrace() {
        request(false);

        assertEquals(2, spans().size());
        TraceRecord find = spans().get(0);
        assertEquals("find", attr(find, "db.operation.name"));
        assertBelowTheRequest(find);
        // the hand-off is used up: what the I/O thread sends later is a Root Span
        assertEquals(0, ctx(spans().get(1)).getParentId());
    }

    @Test
    public void aCheckoutOutsideATraceMakesNoAsyncSpan() {
        app.call(APP, "pooled", true);
        app.call(APP, "pooled", false);

        assertEquals(4, spans().size());
        assertTrue(ofType("async").isEmpty());
    }
}
