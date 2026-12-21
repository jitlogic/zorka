package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.instrument.test.support.FaultValues;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * Hostile configurations and registries never reach the application and never stop a cycle: constructors return,
 * a sound consumer beside them still exports, a throwing consumer read is skipped with one warning per class. The
 * fault-injection kit ({@code FaultInjectionUnitTest}) pushes nulls, wrong types and hostile objects through the
 * {@code KAFKA_CONSUMER_INIT} chain.
 */
public class KafkaLagFaultUnitTest extends KafkaLagTestBase {

    @Test
    public void hostileConfigurationsAndRegistriesLeaveTheCycleAndASoundConsumerAlone() {
        try (LogCapture log = LogCapture.start()) {
            start();
            Object sound = call("registry");
            call("lag", sound, "t-0.records-lag", 2.0);
            Object c0 = call("consumer", "classic", "g", sound);

            assertNotNull(call("consumerWithValues", FaultValues.hostileMap()));

            Object noGroup = call("registry");
            call("lag", noGroup, "u-0.records-lag", 1.0);
            Object c1 = call("consumerWithFailingGroup", "legacy", noGroup);

            Object hostileSensors = call("registry");
            call("total", hostileSensors, "rebalance-total", 4.0);
            call("sensors", hostileSensors, FaultValues.hostileMap());
            Object c2 = call("consumer", "async", "h", hostileSensors);
            Object c3 = call("consumer", "async", "h", hostileSensors);

            Object failing = call("registry");
            call("lag", failing, "v-0.records-lag", 7.0);
            call("lag", failing, "v-1.records-lag", 8.0);
            call("lag", failing, "v-2.records-lag", 9.0);
            call("failSensor", failing, "v-1.records-lag");
            call("failValue", failing, "v-2.records-lag");
            Object c4 = call("consumer", "legacy", "g", failing);

            cycle();
            cycle();

            assertEquals(map("[g, t]", 2, "[null, u]", 1, "[g, v]", 7), series(LAG));
            assertEquals("a consumer whose read throws adds no rebalances", map(), series(REBALANCES));
            assertEquals(0, call("hostileCalls"));
            List<String> w = new ArrayList<String>();
            for (String l : log.lines(ZorkaLogLevel.WARN)) {
                if (l.contains("AsyncKafkaConsumer") || l.contains("KafkaConsumer")) {
                    w.add(l);
                }
            }
            assertEquals(w.toString(), 2, count(w, "Kafka consumer"));
            assertEquals(w.toString(), 0, count(w, "No field"));
            reachable(c0, c1, c2, c3, c4);
        }
    }

    private static int count(List<String> lines, String text) {
        int n = 0;
        for (String l : lines) {
            if (l.contains(text)) {
                n++;
            }
        }
        return n;
    }
}
