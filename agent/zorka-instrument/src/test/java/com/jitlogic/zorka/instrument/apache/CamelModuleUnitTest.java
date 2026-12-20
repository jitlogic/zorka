package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.apache.fake.FakeCamelExchange;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** {@code apache/camel}: Trace Type {@code integration}, {@code code.function.name}, {@code integration.route}. */
public class CamelModuleUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    @Test
    public void processorCallBeginsAnIntegrationSpanOnTheRoute() {
        fixture = InstrumentFixture.builder().tracer(true).modules("apache/camel").start();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", this);
        rec.put("EXCH", new FakeCamelExchange());

        fixture.run("CAMEL_PROCESSOR", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals(TraceTypes.INTEGRATION, fixture.traceType());
        assertEquals(a.toString(), getClass().getName() + ".process", a.get("code.function.name"));
        assertEquals("orders-route", a.get("integration.route"));
        assertEquals("camel-1", a.get("camel.context.name"));
        assertFalse(a.toString(), a.containsKey("camel.component.class"));
    }
}
