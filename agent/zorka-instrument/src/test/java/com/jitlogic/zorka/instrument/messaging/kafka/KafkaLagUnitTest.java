package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.Assume;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.lang.ref.WeakReference;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * {@code messaging.kafka.consumer.lag} and {@code messaging.kafka.consumer.rebalances} over hostile fake consumers
 * (3.3 shape, classic and async delegates) and fake registries: sums, removal, the queue bound, rebalance deltas, and
 * never a consumer call.
 */
public class KafkaLagUnitTest extends KafkaLagTestBase {

    /** The acceptance registries: two consumers of {@code g} in the given shape; returns {first, r1, second, r2}. */
    private Object[] twoConsumers(String shape) {
        Object r1 = call("registry");
        call("lag", r1, "a.b-0.records-lag", 3.0);
        call("lag", r1, "a.b-1.records-lag", 4.0);
        call("lag", r1, "a_b-0.records-lag.deprecated", 3.0);
        call("lag", r1, "other-0.records-lag", 5.0);
        Object r2 = call("registry");
        call("lag", r2, "a.b-2.records-lag", 1.0);
        Object c1 = call("consumer", shape, "g", r1);
        Object c2 = call("consumer", shape, "g", r2);
        return new Object[]{c1, r1, c2, r2};
    }

    private void sumsPerGroupAndTopic(String shape) {
        start();
        Object[] c = twoConsumers(shape);
        cycle();
        assertEquals(map("[g, a.b]", 8, "[g, other]", 5), series(LAG));
        assertEquals(8.0, f.zabbix("messaging.kafka.consumer.lag.value[g,a.b]"));
        assertEquals(0, call("hostileCalls"));
        reachable(c);
    }

    @Test
    public void theLagOfReplyTopicsIsOneTemporarySeriesPerGroup() {
        start();
        f.module(KafkaModule.class).replyTopics.register("replies.a");
        f.module(KafkaModule.class).replyTopics.register("replies.b");
        Object r = call("registry");
        call("lag", r, "replies.a-0.records-lag", 2.0);
        call("lag", r, "replies.b-0.records-lag", 3.0);
        call("lag", r, "orders-0.records-lag", 7.0);
        Object c = call("consumer", "classic", "g", r);
        cycle();
        assertEquals(map("[g, (temporary)]", 5, "[g, orders]", 7), series(LAG));
        assertEquals(5.0, f.zabbix("messaging.kafka.consumer.lag.value[g,(temporary)]"));
        reachable(c);
    }

    @Test
    public void legacyConsumersAreSummedPerGroupAndTopic() {
        sumsPerGroupAndTopic("legacy");
    }

    @Test
    public void classicDelegatesAreSummedPerGroupAndTopic() {
        sumsPerGroupAndTopic("classic");
    }

    @Test
    public void asyncDelegatesAreSummedPerGroupAndTopic() {
        sumsPerGroupAndTopic("async");
    }

    @Test
    public void aRemovedSensorDropsFromTheSumNextCycle() {
        start();
        Object[] c = twoConsumers("classic");
        cycle();
        call("removeSensor", c[1], "a.b-1.records-lag");
        call("removeSensor", c[1], "other-0.records-lag");
        cycle();
        assertEquals(map("[g, a.b]", 4), series(LAG));
        call("lag", c[3], "a.b-2.records-lag", 0.0);
        cycle();
        assertEquals(map("[g, a.b]", 3), series(LAG));
        assertEquals(0, call("hostileCalls"));
    }

    @Test
    public void aClosedConsumerIsRemovedNextCycle() {
        for (String shape : new String[]{"legacy", "classic", "async"}) {
            start();
            Object[] c = twoConsumers(shape);
            cycle();
            call("close", c[0]);
            cycle();
            assertEquals(shape, map("[g, a.b]", 1), series(LAG));
            call("close", c[2]);
            cycle();
            assertEquals(shape, map(), series(LAG));
            assertNull(f.zabbix("messaging.kafka.consumer.lag.value[g,a.b]"));
            assertEquals(0, call("hostileCalls"));
            f.close();
            f = null;
        }
    }

    @Test
    public void aCollectedConsumerIsRemoved() {
        start();
        Object r = call("registry");
        call("lag", r, "t-0.records-lag", 2.0);
        WeakReference<Object> ref = new WeakReference<Object>(call("consumer", "legacy", "g", r));
        cycle();
        assertEquals(map("[g, t]", 2), series(LAG));
        long end = System.currentTimeMillis() + 10000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            sleep(20);
        }
        Assume.assumeTrue("consumer not collected within 10 s", ref.get() == null);
        cycle();
        assertEquals(map(), series(LAG));
    }

    @Test
    public void nonFiniteAndValuelessSensorsAreSkipped() {
        start();
        Object r = call("registry");
        call("lag", r, "t-0.records-lag", 2.0);
        call("lag", r, "t-1.records-lag", Double.NaN);
        call("emptySensor", r, "t-2.records-lag");
        call("lag", r, "u-0.records-lag", Double.POSITIVE_INFINITY);
        Object c = call("consumer", "async", null, r);
        cycle();
        assertEquals(map("[null, t]", 2), series(LAG));
        assertEquals(0, call("hostileCalls"));
        reachable(c);
    }

    @Test
    public void constructionsOverTheQueueBoundAreDroppedAndCounted() {
        start("metrics.series.max", "2");
        Object r = call("registry");
        Object a = call("consumer", "legacy", "g", r);
        Object b = call("consumer", "classic", "g", r);
        Object c = call("consumer", "async", "g", r);
        assertEquals(1L, AgentDiagnostics.get(AgentDiagnostics.STATE_DROPPED));
        cycle();
        Object d = call("consumer", "async", "h", r);
        cycle();
        assertEquals(2L, AgentDiagnostics.get(AgentDiagnostics.STATE_DROPPED));
        assertEquals(0, call("hostileCalls"));
        reachable(a, b, c, d);
    }

    @Test
    public void aClosedConsumerFreesItsSlotForOneBuiltInTheSameInterval() {
        start("metrics.series.max", "2");
        Object r1 = call("registry");
        call("lag", r1, "t-0.records-lag", 1.0);
        Object r2 = call("registry");
        call("lag", r2, "t-1.records-lag", 2.0);
        Object a = call("consumer", "legacy", "g", r1);
        Object b = call("consumer", "classic", "g", r2);
        cycle();
        call("close", a);
        Object r3 = call("registry");
        call("lag", r3, "t-2.records-lag", 3.0);
        Object c = call("consumer", "async", "g", r3);
        cycle();
        assertEquals("b and c, one series (the bound also limits series)", map("[g, t]", 5), series(LAG));
        assertEquals(0L, AgentDiagnostics.get(AgentDiagnostics.STATE_DROPPED));
        reachable(a, b, c);
    }

    @Test
    public void rebalanceDeltasRaiseTheCounterAndClosingNeverLowersIt() {
        start();
        Object r1 = call("registry");
        call("total", r1, "rebalance-total", 1.0);
        call("total", r1, "failed-rebalance-total", 0.0);
        Object c1 = call("consumer", "classic", "g", r1);
        cycle();
        assertEquals(map("[g, null]", 1), series(REBALANCES));
        call("total", r1, "rebalance-total", 3.0);
        call("total", r1, "failed-rebalance-total", 1.0);
        cycle();
        assertEquals(map("[g, null]", 3, "[g, _OTHER]", 1), series(REBALANCES));
        call("close", c1);
        cycle();
        cycle();
        assertEquals(map("[g, null]", 3, "[g, _OTHER]", 1), series(REBALANCES));

        Object r2 = call("registry");
        call("total", r2, "rebalance-total", 2.0);
        Object c2 = call("consumer", "async", "g", r2);
        cycle();
        assertEquals(map("[g, null]", 5, "[g, _OTHER]", 1), series(REBALANCES));
        assertEquals(6.0, ((Number) f.zabbix("messaging.kafka.consumer.rebalances.count[g]")).doubleValue(), 0);
        assertEquals(0, call("hostileCalls"));
        reachable(c1, c2);
    }

    @Test
    public void kafkaInstrumentNoTracksNoConsumer() {
        start("kafka.instrument", "no");
        Object r = call("registry");
        call("lag", r, "t-0.records-lag", 2.0);
        call("consumer", "legacy", "g", r);
        cycle();
        assertEquals(map(), series(LAG));
        assertNull(f.agent().getMetricStore().find(LAG));
    }

    @Test
    public void soundConsumersOfEveryShapeLogNoWarning() {
        start();
        try (LogCapture log = LogCapture.start()) {
            Object[] legacy = twoConsumers("legacy");
            Object[] classic = twoConsumers("classic");
            Object[] async = twoConsumers("async");
            cycle();
            call("close", legacy[0]);
            call("close", classic[0]);
            call("close", async[0]);
            cycle();
            cycle();
            assertEquals(Collections.emptyList(), log.lines(ZorkaLogLevel.WARN));
            assertEquals(0, call("hostileCalls"));
            reachable(legacy, classic, async);
        }
    }
}
