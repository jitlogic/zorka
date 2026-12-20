package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.libs.fake.FakeHystrixCommand;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** {@code libs/hystrix}: Trace Type {@code breaker}, {@code breaker.system}, {@code breaker.group}, {@code breaker.name}. */
public class HystrixModuleUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    @Test
    public void bothProbesBeginABreakerSpanWithRenamedAttributes() {
        fixture = InstrumentFixture.builder().tracer(true).modules("libs/hystrix").start();

        for (String probe : new String[]{"HYSTRIX_COMMAND_OUT", "HYSTRIX_COMMAND_IN"}) {
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("THIS", new FakeHystrixCommand());

            fixture.run(probe, rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

            Map<String, Object> a = fixture.traceAttrs();
            assertEquals(probe, TraceTypes.BREAKER, fixture.traceType());
            assertEquals(probe + " " + a, "hystrix", a.get("breaker.system"));
            assertEquals(probe, "orders", a.get("breaker.group"));
            assertEquals(probe, "loadOrder", a.get("breaker.name"));
            assertFalse(probe + " " + a, a.containsKey("breaker.type") || a.containsKey("breaker.key"));
        }
    }
}
