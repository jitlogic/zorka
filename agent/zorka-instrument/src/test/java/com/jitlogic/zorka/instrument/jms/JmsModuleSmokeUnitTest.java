package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.jms.fake.FakeMapMessage;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/** {@code JAVAX_JMS_LISTENER} on a fake map message, tracer on. */
public class JmsModuleSmokeUnitTest {

    private InstrumentFixture fixture;

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().tracer(true).modules("jms")
            .prop("jms.fetch.map", "yes")
            .prop("jms.fetch.attrs", "no")
            .start();
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    @Test
    public void byteArrayMapValueIsHex() {
        FakeMapMessage msg = new FakeMapMessage()
            .put("body", "Hello".getBytes(StandardCharsets.US_ASCII))
            .put("s", "abc")
            .put("n", 42);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MSG", msg);

        fixture.run("JAVAX_JMS_LISTENER", rec, SpyLib.ON_ENTER);

        Map<String, Object> attrs = fixture.traceAttrs();
        assertEquals(attrs.toString(), "48656c6c6f", attrs.get("message.map.body"));
        assertEquals("abc", attrs.get("message.map.s"));
        assertEquals("42", attrs.get("message.map.n"));
    }
}
