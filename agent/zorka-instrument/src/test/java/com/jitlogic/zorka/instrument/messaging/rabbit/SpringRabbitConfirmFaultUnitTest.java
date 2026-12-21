package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;
import org.junit.Before;
import org.junit.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.connection.PendingConfirm;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Faults of the confirm Probes (acceptance item 4): the publish holder is empty after every publish, the custom
 * processors given nulls, throwing getters and values of other types throw nothing, and hooked calls with such values
 * are unchanged.
 */
public class SpringRabbitConfirmFaultUnitTest extends RabbitTestBase {

    private final DynImpl dyn = new DynImpl(new ArrayList<String>()::add);

    /** An object whose {@code toString} and every getter throw. */
    public static class Hostile {
        public String getExchange() {
            throw new IllegalStateException("hostile");
        }

        public Object getCorrelationData() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("hostile");
        }
    }

    /** A {@code PendingConfirm} whose getters throw. */
    public static class HostilePending extends PendingConfirm {
        public HostilePending() {
            super(new CorrelationData("x"), 0L);
        }

        @Override
        public boolean isReturned() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public CorrelationData getCorrelationData() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public String getCause() {
            throw new IllegalStateException("hostile");
        }
    }

    @Before
    public void resetHolder() {
        SpringRabbitConfirmProbes.reset();
    }

    private static List<Object> faultyValues() {
        return Arrays.asList(null, "text", 42, Boolean.TRUE, new Hostile(), new HostilePending(), new Object(),
            TimeUnit.SECONDS, Collections.emptyMap());
    }

    private static void runAll(SpyProcessor p, String... fields) {
        for (Object v : faultyValues()) {
            for (Object w : faultyValues()) {
                Map<String, Object> rec = new HashMap<String, Object>();
                for (int i = 0; i < fields.length; i++) {
                    rec.put(fields[i], i % 2 == 0 ? v : w);
                }
                p.process(rec);
            }
        }
        p.process(new HashMap<String, Object>());
    }

    @Test
    public void theHolderIsEmptyAfterAPublishThatReturns() {
        run("templateSend", opts("exchange", "ex", "routingKey", "rk"));
        assertNull(SpringRabbitConfirmProbes.current());
    }

    @Test
    public void theHolderIsEmptyAfterAPublishThatThrows() {
        try {
            run("templateSend", opts("exchange", "ex", "routingKey", "rk", "brokerDown", true));
            fail("the exception must reach the application");
        } catch (RuntimeException e) {
            assertEquals("org.springframework.amqp.AmqpConnectException", e.getClass().getName());
        }
        assertNull(SpringRabbitConfirmProbes.current());
    }

    @Test
    public void theHolderIsEmptyAfterTheRequestReplyPathAndAGuardedInnerDoSend() {
        run("templateSend", opts("exchange", "", "routingKey", "rpc", "via", "sendAndReceive"));
        assertNull(SpringRabbitConfirmProbes.current());
        app.call("com.example.rabbitapp.RabbitConfirmScenarios", "confirm", opts("routingKey", "q", "count", 2));
        assertNull(SpringRabbitConfirmProbes.current());
        assertEquals("the inner doSend kept the outer send's destination", 2, spans("settle").size());
        assertEquals("q", attr(spans("settle").get(1), "messaging.destination.name"));
    }

    @Test
    public void theCustomProcessorsThrowNothing() {
        runAll(SpringRabbitConfirmProbes.confirmFacts(dyn, true), SpringRabbitConfirmProbes.ACK,
            SpringRabbitConfirmProbes.PENDING);
        runAll(SpringRabbitConfirmProbes.returnFacts(dyn), SpringRabbitConfirmProbes.RET);
        runAll(SpringRabbitConfirmProbes.hold(), RabbitFacts.DEST_NAME, RabbitFacts.DEST_TEMP, RabbitFacts.DEST_ANON);
        runAll(SpringRabbitConfirmProbes.held(), RabbitFacts.DEST_NAME);
        runAll(SpringRabbitConfirmProbes.release(), RabbitFacts.DEST_NAME);
        assertNull(SpringRabbitConfirmProbes.current());
    }

    @Test
    public void theHolderKeepsStringsAndBooleansOnly() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitFacts.DEST_NAME, new StringBuilder("q"));
        rec.put(RabbitFacts.DEST_TEMP, "yes");
        rec.put(RabbitFacts.DEST_ANON, Boolean.TRUE);
        SpringRabbitConfirmProbes.hold().process(rec);

        Map<String, Object> out = SpringRabbitConfirmProbes.held().process(new HashMap<String, Object>());
        assertEquals("q", out.get(RabbitFacts.DEST_NAME));
        assertNull(out.get(RabbitFacts.DEST_TEMP));
        assertEquals(Boolean.TRUE, out.get(RabbitFacts.DEST_ANON));
        SpringRabbitConfirmProbes.release().process(rec);
        assertNull(SpringRabbitConfirmProbes.current());
    }

    @Test
    public void aConfirmOfUnexpectedValuesCountsNothingOrOnlyTheOutcome() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(SpringRabbitConfirmProbes.ACK, Boolean.FALSE);
        assertNull("no PendingConfirm", SpringRabbitConfirmProbes.confirmFacts(dyn, true).process(rec));
        rec.put(SpringRabbitConfirmProbes.PENDING, "text");
        assertNull(SpringRabbitConfirmProbes.confirmFacts(dyn, true).process(rec));

        rec.put(SpringRabbitConfirmProbes.PENDING, new HostilePending());
        Map<String, Object> out = SpringRabbitConfirmProbes.confirmFacts(dyn, true).process(rec);
        assertEquals("nack", out.get(MessagingMetrics.OPERATION));
        assertEquals("nack", out.get(SpringRabbitConfirmProbes.ERR));
        assertEquals("nack", out.get(Spy.ERROR_TYPE));
        assertNull(out.get(SpringRabbitConfirmProbes.RETURNED));
        assertNull(out.get(SpringRabbitConfirmProbes.CAUSE));

        rec.put(SpringRabbitConfirmProbes.ACK, "true");
        assertNull("not a Boolean", SpringRabbitConfirmProbes.confirmFacts(dyn, true).process(rec));
    }

    @Test
    public void withoutTheTracerAConfirmReadsNothingFromThePendingConfirm() {
        final List<String> calls = new ArrayList<String>();
        Dyn counting = (Dyn) Proxy.newProxyInstance(Dyn.class.getClassLoader(), new Class<?>[]{Dyn.class},
            (proxy, m, args) -> {
                calls.add(m.getName() + " " + (args != null && args.length > 1 ? args[1] : ""));
                return m.invoke(dyn, args);
            });
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(SpringRabbitConfirmProbes.ACK, Boolean.FALSE);
        rec.put(SpringRabbitConfirmProbes.PENDING, new HostilePending());

        Map<String, Object> out = SpringRabbitConfirmProbes.confirmFacts(counting, false).process(rec);

        assertEquals("nack", out.get(MessagingMetrics.OPERATION));
        assertEquals("nack", out.get(Spy.ERROR_TYPE));
        assertTrue("no getter called: " + calls, calls.isEmpty());
        SpringRabbitConfirmProbes.confirmFacts(counting, true).process(rec);
        assertFalse("the traced form reads the getters", calls.isEmpty());
    }

    @Test
    public void aReturnThatIsNotOneIsDropped() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(SpringRabbitConfirmProbes.RET, "text");
        assertNull(SpringRabbitConfirmProbes.returnFacts(dyn).process(rec));
        rec.put(SpringRabbitConfirmProbes.RET, new Hostile());
        assertNull(SpringRabbitConfirmProbes.returnFacts(dyn).process(rec));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void aConfirmWithoutPendingConfirmAndANullReturnLeaveTheCallsUnchanged() {
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = (Map<String, Object>) app.call("com.example.rabbitapp.RabbitConfirmScenarios",
            "confirm", opts("routingKey", "q", "faults", true, "confirmCallback", true));

        assertEquals(1, r.get("published"));
        assertEquals(1, r.get("acks"));
        assertEquals(1, r.get("callbacks"));
        assertEquals(0, r.get("returns"));
        assertNull(r.get("thrown"));
        assertEquals(1, spans("settle").size());
        assertEquals(Collections.singletonMap("[ack]", 1L), series(SpringRabbitConfirmUnitTest.CONFIRMS));
        assertTrue(series(SpringRabbitConfirmUnitTest.RETURNS).isEmpty());
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
