package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The server's answer, which may quote values of documents, is in the message of its errors: it is not recorded. */
public class MongoMessagesUnitTest extends MongoTestBase {

    /** Class and message of every exception recorded for a failed request. */
    private String recorded(String outcome, boolean wrapped) {
        out.clear();
        traceRequests("failingRequest");
        try {
            app.call(APP, "failingRequest", outcome, wrapped);
            fail("no exception");
        } catch (RuntimeException e) {
            // the application's
        }
        List<String> ret = new ArrayList<String>();
        synchronized (out) {
            for (TraceRecord r : out) {
                collect(r, ret);
            }
        }
        return ret.toString();
    }

    private void collect(TraceRecord r, List<String> ret) {
        for (Object e = r.getException(); e instanceof SymbolicException; e = ((SymbolicException) e).getCause()) {
            SymbolicException ex = (SymbolicException) e;
            ret.add(f.symbols().symbolName(ex.getClassId()) + ": " + ex.getMessage());
        }
        for (int i = 0; i < r.numChildren(); i++) {
            collect(r.getChild(i), ret);
        }
    }

    private void assertServersAnswerIsLeftOut() {
        for (boolean wrapped : new boolean[] {false, true}) {
            String recorded = recorded("command error", wrapped);
            assertTrue(recorded, recorded.contains(COMMAND_EXCEPTION));
            assertEquals(recorded, wrapped, recorded.contains("java.lang.IllegalStateException"));
            assertFalse(recorded, recorded.contains("s3cret"));
        }
    }

    @Test
    public void theMessageOfAServerErrorAndOfItsWrapperIsLeftOut() {
        assertServersAnswerIsLeftOut();
    }

    @Test
    public void soItIsWithTheGroupOff() {
        restart(true, "mongodb.instrument", "no");
        assertServersAnswerIsLeftOut();
    }

    @Test
    public void theMessageOfTheDriversOwnErrorStays() {
        String recorded = recorded("timeout", false);
        assertTrue(recorded, recorded.contains("com.mongodb.MongoTimeoutException: timed out"));
    }
}
