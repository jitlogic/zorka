package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

/** {@link ProtonCarrier}: application properties of a ProtonJ2 message as trace headers. */
public class ProtonCarrierUnitTest {

    /** A message with ProtonJ2's property accessors. */
    public static class Msg {
        final Map<String, Object> props = new HashMap<String, Object>();
        boolean readOnly;

        public Object property(String key) throws Exception {
            if (readOnly) {
                throw new Exception("ClientException: closed");
            }
            return props.get(key);
        }

        public Msg property(String key, Object value) throws Exception {
            if (readOnly) {
                throw new Exception("ClientException: read only");
            }
            props.put(key, value);
            return this;
        }
    }

    private final List<String> warnings = new ArrayList<String>();
    private final ProtonCarrier carrier = new ProtonCarrier(new DynImpl(warnings::add));

    @Test
    public void readsStringAndBinaryPropertiesAsStrings() {
        Msg m = new Msg();
        m.props.put("traceparent", "00-abc-def-01");
        m.props.put("b3", "x-y-1".getBytes(StandardCharsets.UTF_8));
        m.props.put("n", 42);

        assertEquals("00-abc-def-01", carrier.get(m, "traceparent"));
        assertEquals("x-y-1", carrier.get(m, "b3"));
        assertEquals("42", carrier.get(m, "n"));
        assertNull(carrier.get(m, "tracestate"));
        assertEquals(warnings.toString(), 0, warnings.size());
    }

    @Test
    public void writesAStringProperty() {
        Msg m = new Msg();
        carrier.set(m, "traceparent", "00-abc-def-01");
        assertEquals("00-abc-def-01", m.props.get("traceparent"));
    }

    @Test
    public void aFailingReadGivesNoValueAndAFailingWriteReachesTheAgentWithoutAWarning() {
        Msg m = new Msg();
        m.readOnly = true;
        assertNull(carrier.get(m, "traceparent"));
        try {
            carrier.set(m, "traceparent", "v");
            fail("set must throw so that the tracer skips the carrier");
        } catch (RuntimeException e) {
            // expected
        }
        assertNull(carrier.get(null, "traceparent"));
        assertEquals(warnings.toString(), 0, warnings.size());
        assertNull(carrier.get("not a message", "traceparent"));
    }
}
