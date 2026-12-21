package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class KafkaModuleGroupUnitTest {

    private InstrumentFixture f;

    @After
    public void stop() {
        if (f != null) {
            f.close();
        }
    }

    private Set<String> kafkaProbes(boolean tracer, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("messaging/kafka").tracer(tracer)
            .dtrace(tracer);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        Set<String> ret = new TreeSet<String>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("KAFKA_") || name.startsWith("SPRING_KAFKA_")) {
                ret.add(name);
            }
        }
        return ret;
    }

    @Test
    public void byDefaultTheGroupRegistersItsClientLagAndSpringProbes() {
        assertEquals(new TreeSet<String>(Arrays.asList("KAFKA_COMMIT", "KAFKA_CONSUMER_INIT", "KAFKA_POLL",
            "KAFKA_SEND", "KAFKA_SEND_ACK", "KAFKA_SEND_BEGIN", "SPRING_KAFKA_BATCH", "SPRING_KAFKA_BATCH_FAIL",
            "SPRING_KAFKA_DLT", "SPRING_KAFKA_RECORD", "SPRING_KAFKA_RECORD_FAIL", "SPRING_KAFKA_REQUEST")),
            kafkaProbes(true));
    }

    @Test
    public void kafkaInstrumentNoRegistersNoProbeOfTheModule() {
        assertTrue(kafkaProbes(true, "kafka.instrument", "no").isEmpty());
        assertNull("no lag gauge", f.agent().getMetricStore().find(KafkaLagProbes.LAG));
        assertNull("no rebalance counter", f.agent().getMetricStore().find(KafkaLagProbes.REBALANCES));
    }

    @Test
    public void withoutTheTracerOnlyTheConsumerMetricLagAndSpringProbesAreRegistered() {
        assertEquals(new TreeSet<String>(Arrays.asList("KAFKA_COMMIT", "KAFKA_CONSUMER_INIT", "KAFKA_POLL",
            "SPRING_KAFKA_BATCH", "SPRING_KAFKA_BATCH_FAIL", "SPRING_KAFKA_DLT", "SPRING_KAFKA_RECORD",
            "SPRING_KAFKA_RECORD_FAIL", "SPRING_KAFKA_REQUEST")), kafkaProbes(false));
    }
}
