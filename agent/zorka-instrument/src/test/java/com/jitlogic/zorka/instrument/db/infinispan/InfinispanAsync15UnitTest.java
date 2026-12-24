package com.jitlogic.zorka.instrument.db.infinispan;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Before;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * {@code ISPN_BEGIN_15} and {@code ISPN_DONE_15}: Hot Rod 15.2 and later send through {@code OperationDispatcher},
 * which also receives every response. The fakes are compiled from {@code fixtures/hotrod15} and loaded ahead of the
 * 14.0 fakes of the same names.
 */
public class InfinispanAsync15UnitTest extends InfinispanAsyncCases {

    @ClassRule
    public static final TemporaryFolder CLASSES = new TemporaryFolder();

    @BeforeClass
    public static void compileFakes() {
        Hotrod15Fakes.compileInto(CLASSES.getRoot());
    }

    @Override
    @Before
    public void startAgent() {
        start("db/infinispan", fx -> new TransformingLoader(fx.agent(), CLASSES.getRoot(), PREFIXES));
    }

    @Override
    protected Map<String, Object> options(Object... kv) {
        Map<String, Object> o = opts(kv);
        o.put("transport", Hotrod15Fakes.TRANSPORT);
        return o;
    }

    @Test
    public void aWrappedOperationAndASendToOneAddressGiveOneSpan() {
        async("getAsync", options("wrapped", true));
        async("getAsync", options("direct", true));

        assertEquals(describe(out), 2, spans().size());
        assertEquals(2L, zabbix("db.client.calls[infinispan,,getAsync,orders]"));
    }

    @Test
    public void aFailureThatIsRetriedKeepsTheSpanOpenForTheNextResponse() {
        Map<String, Object> r = async("getAsync", options("retries", 1, "failureOnce",
            new IllegalStateException("connection lost")));

        assertEquals(r.toString(), 2, r.get("requests"));
        assertTrue(r.toString(), r.containsKey("result"));
        TraceRecord span = only();
        assertEquals(describe(out), null, attr(span, "error.type"));
        assertEquals(1L, zabbix("db.client.calls[]"));
        assertEquals(0L, zabbix("db.client.errors[]"));
    }

    @Test
    public void aFailureWithNoRetryLeftEndsTheSpanWithItsError() {
        IllegalStateException error = new IllegalStateException("connection lost");

        Map<String, Object> r = async("getAsync", options("retries", 1, "failure", error));

        assertSame(error, r.get("error"));
        assertEquals(r.toString(), 2, r.get("requests"));
        assertEquals("java.lang.IllegalStateException", attr(only(), "error.type"));
        assertEquals(1L, zabbix("db.client.errors[infinispan]"));
    }
}
