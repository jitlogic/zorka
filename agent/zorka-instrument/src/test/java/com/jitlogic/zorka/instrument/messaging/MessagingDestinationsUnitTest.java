package com.jitlogic.zorka.instrument.messaging;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class MessagingDestinationsUnitTest {

    @Test
    public void temporaryOrAnonymousDestinationIsLabelledTemporary() {
        assertEquals("(temporary)", MessagingDestinations.TEMPORARY);
        assertEquals("(temporary)", MessagingDestinations.label("TEMP.Q.42", true, false));
        assertEquals("(temporary)", MessagingDestinations.label("amq.gen-xyz", false, true));
        assertEquals("(temporary)", MessagingDestinations.label("x", true, true));
        assertEquals("(temporary)", MessagingDestinations.label(null, true, false));
    }

    @Test
    public void otherDestinationsKeepTheirName() {
        assertEquals("orders", MessagingDestinations.label("orders", false, false));
        assertNull(MessagingDestinations.label(null, false, false));
    }

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> r = new HashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            r.put((String) kv[i], kv[i + 1]);
        }
        return r;
    }

    private static Object label(Object... kv) {
        Map<String, Object> r = rec(kv);
        assertSame(r, MessagingDestinations.labelInto("L", "NAME", "TMP", "ANON").process(r));
        assertTrue(r.containsKey("L"));
        return r.get("L");
    }

    @Test
    public void processorReadsBooleanFlagsFromTheRecord() {
        assertEquals("orders", label("NAME", "orders"));
        assertEquals("orders", label("NAME", "orders", "TMP", false, "ANON", false));
        assertEquals("(temporary)", label("NAME", "q1", "TMP", true));
        assertEquals("(temporary)", label("NAME", "q1", "ANON", Boolean.TRUE));
    }

    @Test
    public void processorTakesTheStringTrueOfAnAsyncSpanAttribute() {
        assertEquals("(temporary)", label("NAME", "q1", "TMP", "true"));
        assertEquals("q1", label("NAME", "q1", "TMP", "false"));
    }

    @Test
    public void anythingElseCountsAsFalse() {
        assertEquals("q1", label("NAME", "q1", "TMP", 1, "ANON", "yes"));
        assertEquals("q1", label("NAME", "q1", "TMP", null));
    }

    @Test
    public void missingNameGivesANullLabelThatStaysInTheRecord() {
        assertNull(label("TMP", false));
    }

    @Test
    public void processorWithoutFlagFieldsReadsNoFlag() {
        Map<String, Object> r = rec("NAME", "q");
        MessagingDestinations.labelInto("L", "NAME", null, null).process(r);
        assertEquals("q", r.get("L"));
    }

    @Test
    public void processorNeverThrows() {
        Map<String, Object> r = new HashMap<String, Object>() {
            @Override
            public Object get(Object key) {
                throw new IllegalStateException("get");
            }
        };
        assertSame(r, MessagingDestinations.labelInto("L", "NAME", "TMP", "ANON").process(r));
    }
}
