package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.db.jdbc.JdbcDispatchBase;
import com.jitlogic.zorka.instrument.libs.fake.FakeHystrixCommand;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** {@code libs/hystrix}: Trace Type {@code breaker}, its {@code breaker.*} attributes and {@code breaker.calls}. */
public class HystrixModuleUnitTest extends JdbcDispatchBase {

    private final GaugeScrape scrape = new GaugeScrape();
    private final IllegalStateException failure = new IllegalStateException("application");

    private final Callable<Object> failing = () -> {
        throw failure;
    };

    @Override
    protected String[] prefixes() {
        return new String[]{"com.netflix.hystrix.", "com.example.hystrixapp."};
    }

    @Override
    protected void configure(InstrumentFixture.Builder builder) {
        GaugeScrape.props(builder);
    }

    private void start(boolean tracer) {
        start(BuiltinModules.catalog(), "modules", "libs/hystrix,metrics", "tracer", tracer ? "yes" : "no");
        scrape.attach(f);
        MainSubmitter.setTracer(f.agent().getTracer());
    }

    @After
    public void closeScrape() throws Exception {
        MainSubmitter.setTracer(null);
        scrape.close();
    }

    private Object execute(Callable<Object> body, boolean open, boolean full, Object fallback) {
        return app.call("com.example.hystrixapp.HystrixScenarios", "execute", body, open, full, fallback);
    }

    private void assertSpan(String state, String outcome, boolean error) {
        assertEquals(describe(), 1, out.size());
        TraceRecord span = out.get(0);
        assertEquals(TraceTypes.BREAKER, f.symbols().symbolName(span.getTraceId()));
        assertEquals(describe(), "hystrix orders loadOrder " + state + " " + outcome,
            attr("breaker.system") + " " + attr("breaker.group") + " " + attr("breaker.name") + " "
                + attr("breaker.state") + " " + attr("breaker.outcome"));
        assertEquals(error, span.getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertNoSpyErrors();
    }

    private void assertCounted(int success, int error, int rejected) {
        assertEquals("success error rejected", success + " " + error + " " + rejected,
            counted("success") + " " + counted("error") + " " + counted("rejected"));
    }

    private int counted(String outcome) {
        return (int) scrape.value("breaker_calls_total", "breaker_system=\"hystrix\"",
            "breaker_name=\"loadOrder\"", "breaker_outcome=\"" + outcome + "\"");
    }

    @Test
    public void aSuccessfulCommand() {
        start(true);
        assertEquals("done", execute(() -> "done", false, false, null));
        assertSpan("closed", "success", false);
        assertCounted(1, 0, 0);
    }

    @Test
    public void aFailedCommand() {
        start(true);
        try {
            execute(failing, false, false, null);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
        assertSpan("closed", "error", true);
        assertCounted(0, 1, 0);
    }

    @Test
    public void aFailedCommandWithAFallback() {
        start(true);
        assertEquals("fallback", execute(failing, false, false, "fallback"));
        assertSpan("closed", "error", false);
        assertCounted(0, 1, 0);
    }

    @Test
    public void aShortCircuitedCommand() {
        start(true);
        assertEquals("fallback", execute(failing, true, false, "fallback"));
        assertSpan("open", "rejected", false);
        assertCounted(0, 0, 1);
    }

    @Test
    public void aCommandThatItsPoolRefuses() {
        start(true);
        try {
            execute(failing, false, true, null);
            fail("no exception");
        } catch (IllegalStateException e) {
            assertEquals("rejected", e.getMessage());
        }
        assertSpan("closed", "rejected", true);
        assertCounted(0, 0, 1);
    }

    @Test
    public void withoutTheTracerCommandsAreCounted() {
        start(false);
        assertEquals("done", execute(() -> "done", false, false, null));
        assertEquals("fallback", execute(failing, true, false, "fallback"));
        assertCounted(1, 0, 1);
        assertNoSpyErrors();
    }

    @Test
    public void theInnerProbeBeginsABreakerSpanWithRenamedAttributes() {
        start(true);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeHystrixCommand());

        f.run("HYSTRIX_COMMAND_IN", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);

        Map<String, Object> a = f.traceAttrs();
        assertEquals(TraceTypes.BREAKER, f.traceType());
        assertEquals(a.toString(), "hystrix", a.get("breaker.system"));
        assertEquals("orders", a.get("breaker.group"));
        assertEquals("loadOrder", a.get("breaker.name"));
        assertFalse(a.toString(), a.containsKey("breaker.type") || a.containsKey("breaker.key"));
        assertCounted(0, 0, 0);
    }
}
