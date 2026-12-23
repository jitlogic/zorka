package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.instrument.jms.fake.FakeMessage;
import com.jitlogic.zorka.instrument.jms.fake.FakeProducer;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@link JmsCarrier}: {@code -} to {@code __dash__}, lookup order, the producer-aware carrier, header copy. */
public class JmsCarrierUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final JmsCarrier carrier = new JmsCarrier(new DynImpl(warnings::add));

    @Test
    public void namesWithDashesAreEncoded() {
        assertEquals("x__dash__b3__dash__traceid", JmsCarrier.encode("x-b3-traceid"));
        assertEquals("traceparent", JmsCarrier.encode("traceparent"));
        assertEquals("uberctx__dash__k", JmsCarrier.encode("uberctx-k"));
    }

    @Test
    public void setWritesTheEncodedName() {
        FakeMessage msg = new FakeMessage().rejectDashes();

        carrier.set(msg, "x-b3-traceid", "abc");
        carrier.set(msg, "traceparent", "tp");

        assertEquals("abc", msg.properties().get("x__dash__b3__dash__traceid"));
        assertEquals("tp", msg.properties().get("traceparent"));
        assertEquals(2, msg.properties().size());
    }

    @Test
    public void getReadsTheEncodedNameFirstThenTheRawOne() {
        FakeMessage both = new FakeMessage().property("x__dash__b3__dash__traceid", "enc")
            .property("x-b3-traceid", "raw");
        FakeMessage raw = new FakeMessage().property("x-b3-traceid", "raw");

        assertEquals("enc", carrier.get(both, "x-b3-traceid"));
        assertEquals("raw", carrier.get(raw, "x-b3-traceid"));
        assertNull(carrier.get(new FakeMessage(), "x-b3-traceid"));
        assertNull(carrier.get(null, "traceparent"));
    }

    @Test
    public void setOnAReadOnlyMessageThrowsForTheTracerToSkip() {
        FakeMessage msg = new FakeMessage().readOnly();
        try {
            carrier.set(msg, "traceparent", "tp");
            fail("no exception");
        } catch (RuntimeException e) {
            assertTrue(msg.properties().isEmpty());
        }
    }

    @Test
    public void producerAwareCarrierReadsTheProducerFirstAndWritesTheMessage() {
        FakeProducer producer = new FakeProducer().setProperty("traceparent", "from-producer");
        FakeMessage msg = new FakeMessage().property("b3", "from-message");
        Object c = JmsCarrier.producerAware(producer, msg);

        assertEquals("from-producer", carrier.get(c, "traceparent"));
        assertEquals("from-message", carrier.get(c, "b3"));
        carrier.set(c, "x-b3-spanid", "s");
        assertEquals("s", msg.properties().get("x__dash__b3__dash__spanid"));
    }

    @Test
    public void carrierIntoPutsTheMessageOrTheProducerAwareCarrier() {
        FakeProducer producer = new FakeProducer();
        FakeMessage msg = new FakeMessage();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", msg);
        rec.put("THIS", producer);

        JmsCarrier.carrierInto("C1", null, "MSG").process(rec);
        JmsCarrier.carrierInto("C2", "THIS", "MSG").process(rec);

        assertSame(msg, rec.get("C1"));
        carrier.set(rec.get("C2"), "traceparent", "tp");
        assertEquals("tp", msg.properties().get("traceparent"));
    }

    @Test
    public void headersIntoCopiesEncodedAndRawContextPropertiesUnderRawNames() {
        FakeMessage msg = new FakeMessage().property("x__dash__b3__dash__traceid", "t")
            .property("x-b3-spanid", "s").property("traceparent", "tp").property("tenant", "x");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", msg);

        JmsCarrier.headersInto(new DynImpl(warnings::add), "MSG").process(rec);

        assertEquals("t", rec.get("x-b3-traceid"));
        assertEquals("s", rec.get("x-b3-spanid"));
        assertEquals("tp", rec.get("traceparent"));
        assertFalse(rec.containsKey("tenant"));
        assertFalse(rec.containsKey("b3"));
    }

    @Test
    public void headersIntoNeverThrows() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", new Object() {
            public boolean propertyExists(String n) {
                throw new IllegalStateException("boom");
            }
        });

        assertSame(rec, JmsCarrier.headersInto(new DynImpl(warnings::add), "MSG").process(rec));
    }

    @Test
    public void excludedPropertiesCoverRawAndEncodedContextNames() {
        List<String> ex = JmsCarrier.contextProperties();
        for (String h : Tracer.CTX_HEADERS) {
            assertTrue(h, matches(ex, h));
            assertTrue(h, matches(ex, JmsCarrier.encode(h)));
        }
        assertTrue(matches(ex, "uberctx-tenant"));
        assertTrue(matches(ex, "uberctx__dash__tenant"));
        assertFalse(matches(ex, "tenant"));
        assertFalse(matches(ex, "JMSXDeliveryCount"));
    }

    private static boolean matches(List<String> matchers, String name) {
        for (String m : matchers) {
            if (m.startsWith("~") ? Pattern.matches(m.substring(1), name) : m.equals(name)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void everyNameIsEncodedByReplacingItsDashes() {
        List<String> names = new ArrayList<String>(Tracer.CTX_HEADERS);
        names.addAll(Arrays.asList("uberctx-a-b", "uberctx-", "-", "--", "", "tenant", "X-B3-TraceId"));
        for (String n : names) {
            assertEquals(n, n.replace("-", JmsCarrier.DASH), JmsCarrier.encode(n));
        }
    }
}
