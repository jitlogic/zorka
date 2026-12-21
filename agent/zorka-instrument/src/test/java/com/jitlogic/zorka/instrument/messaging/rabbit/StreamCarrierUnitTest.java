package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.codec.QpidProtonCodec;
import com.rabbitmq.stream.codec.WrapperMessageBuilder;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@link StreamCarrier} on the two message classes of the client's default codecs (acceptance item 4): where
 * {@code set} writes (the map that is encoded, not the Qpid Proton wrapper's copy), what {@code get} returns, and
 * that nothing throws for messages without application properties or for objects that are not messages.
 */
public class StreamCarrierUnitTest {

    private static final String TP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    private final List<String> warnings = new ArrayList<String>();
    private final StreamCarrier carrier = new StreamCarrier(new DynImpl(warnings::add));

    private static Map<String, Object> props(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    public void setOnAQpidProtonWrapperWritesIntoTheEncodedMapNotIntoTheCopy() {
        Message m = QpidProtonCodec.wrap(props("e2e_seq", 1), "id");

        carrier.set(m, "traceparent", TP);

        assertEquals(TP, QpidProtonCodec.encoded(m).get("traceparent"));
        assertEquals("the lazy copy is left alone", TP, m.getApplicationProperties().get("traceparent"));
        assertEquals(TP, carrier.get(m, "traceparent"));
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void setOnASimpleMessageWritesIntoItsApplicationProperties() {
        Message m = WrapperMessageBuilder.simple(props("a", "b"), null);

        carrier.set(m, "traceparent", TP);

        assertEquals(TP, WrapperMessageBuilder.encoded(m).get("traceparent"));
        assertEquals(TP, carrier.get(m, "traceparent"));
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void aMessageWithoutApplicationPropertiesGetsNothingAndNothingThrows() {
        Message qpid = QpidProtonCodec.wrap(null, "id");
        Message simple = WrapperMessageBuilder.simple(null, null);

        carrier.set(qpid, "traceparent", TP);
        carrier.set(simple, "traceparent", TP);

        assertNull(QpidProtonCodec.encoded(qpid));
        assertNull(WrapperMessageBuilder.encoded(simple));
        assertNull(carrier.get(qpid, "traceparent"));
        assertNull(carrier.get(simple, "traceparent"));
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void getReturnsToStringAndUtf8ForByteArrays() {
        Message m = WrapperMessageBuilder.simple(props("traceparent", TP,
            "tracestate", "a=b".getBytes(StandardCharsets.UTF_8), "n", 42), null);

        assertEquals(TP, carrier.get(m, "traceparent"));
        assertEquals("a=b", carrier.get(m, "tracestate"));
        assertEquals("42", carrier.get(m, "n"));
        assertNull(carrier.get(m, "missing"));
    }

    @Test
    public void anObjectThatIsNotAStreamMessageIsNeitherReadNorWritten() {
        Map<String, Object> map = new HashMap<String, Object>();

        assertNull(carrier.get(null, "traceparent"));
        assertNull(carrier.get("text", "traceparent"));
        assertNull(carrier.get(map, "traceparent"));
        carrier.set(null, "traceparent", TP);
        carrier.set("text", "traceparent", TP);
        carrier.set(map, "traceparent", TP);

        assertTrue(map.isEmpty());
    }

    @Test
    public void headersIntoCopiesTheContextHeadersOnly() {
        Message m = WrapperMessageBuilder.simple(props("traceparent", TP, "tracestate", "a=b", "other", "x"), null);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", m);

        SpyProcessor p = StreamCarrier.headersInto(carrier, "MSG");
        assertEquals(rec, p.process(rec));

        assertEquals(TP, rec.get("traceparent"));
        assertEquals("a=b", rec.get("tracestate"));
        assertFalse(rec.containsKey("other"));
        for (String h : Tracer.CTX_HEADERS) {
            assertTrue(h.equals("traceparent") || h.equals("tracestate") || !rec.containsKey(h));
        }
        assertEquals(Collections.emptyList(), warnings);
    }
}
