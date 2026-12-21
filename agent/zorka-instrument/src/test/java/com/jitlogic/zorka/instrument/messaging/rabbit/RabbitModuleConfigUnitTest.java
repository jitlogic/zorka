package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Configuration of {@code messaging/rabbit}: the group key, the obsolete key and the tracer switches. */
public class RabbitModuleConfigUnitTest extends RabbitTestBase {

    private static final String AMQP1 = "com.example.rabbitapp.RabbitAmqp1Scenarios";

    private void restart(boolean tracer, String... props) {
        stopAgent();
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("messaging/rabbit").tracer(tracer)
            .dtrace(tracer).prop("tracer.min.trace.time", "0").prop("tracer.min.method.time", "0");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        f.agent().getTracerLib().output(obj -> out.add((TraceRecord) obj));
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), "org.springframework.amqp.", "com.rabbitmq.", "com.example.rabbitapp.");
    }

    private Set<String> probes() {
        Set<String> ret = new TreeSet<String>();
        for (String name : f.sdefs().keySet()) {
            if (name.startsWith("SPRING_RABBIT_") || name.startsWith("RABBIT_CLIENT_")
                || name.startsWith("RABBIT_AMQP1_")) {
                ret.add(name);
            }
        }
        return ret;
    }

    @Test
    public void byDefaultTheGroupRegistersItsThirteenProbes() {
        assertEquals(new TreeSet<String>(Arrays.asList("RABBIT_CLIENT_CONSUMER", "RABBIT_CLIENT_PUBLISH",
            "SPRING_RABBIT_DO_SEND", "SPRING_RABBIT_LISTENER", "SPRING_RABBIT_SEND", "SPRING_RABBIT_TO_RABBIT",
            "SPRING_RABBIT_CONFIRM_PENDING", "SPRING_RABBIT_CONFIRM", "SPRING_RABBIT_RETURN",
            "RABBIT_AMQP1_PUBLISH", "RABBIT_AMQP1_OUTCOME", "RABBIT_AMQP1_HANDLER", "RABBIT_AMQP1_SETTLE")),
            probes());
    }

    @Test
    public void rabbitInstrumentNoRegistersNothingAndRecordsNothing() {
        restart(true, "rabbit.instrument", "no");

        assertTrue(probes().isEmpty());
        run("templateSend", opts("exchange", "ex", "routingKey", "rk"));
        run("roundTrip", opts("queue", "q", "consumer", "app", "raw", true));
        run("listener", opts("exchange", "", "routingKey", "q", "queue", "q"));
        app.call(AMQP1, "publish", opts("address", "/queues/q"));
        app.call(AMQP1, "consume", opts("queue", "q", "handler", "spring", "published", true));
        assertEquals(0, spans("send").size() + spans("process").size());
        assertEquals(Collections.emptyMap(), series(SENT));
        assertEquals(Collections.emptyMap(), series(OPERATION));
        assertEquals(Collections.emptyMap(), series(PROCESS));
        assertEquals(Collections.emptyMap(), series(CONSUMED));
    }

    @Test
    public void theObsoleteSpringKeyWarnsOnce() {
        try (LogCapture log = LogCapture.start()) {
            restart(true, "spring.amqp.rabbit", "no");
            int n = 0;
            for (String l : log.lines(ZorkaLogLevel.WARN)) {
                if (l.contains("'spring.amqp.rabbit'") && l.contains("obsolete")) {
                    n++;
                }
            }
            assertEquals(1, n);
            assertEquals("the obsolete key switches nothing off", 13, probes().size());
        }
    }

    @Test
    public void withoutTheTracerOnlyTheAmqp1HandlerIsRegisteredAndCountsProcessedMessages() {
        restart(false);

        Set<String> amqp1 = new TreeSet<String>();
        for (String p : probes()) {
            if (p.startsWith("RABBIT_AMQP1_")) {
                amqp1.add(p);
            }
        }
        assertEquals(Collections.singleton("RABBIT_AMQP1_HANDLER"), amqp1);
        app.call(AMQP1, "consume", opts("queue", "q", "handler", "spring", "published", true));
        assertEquals(0, spans("send").size() + spans("process").size());
        assertEquals(Collections.emptyMap(), series(SENT));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 1L), series(CONSUMED));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 1L), series(PROCESS));
    }

    @Test
    public void withoutTheTracerTheMetricsAreStillRecorded() {
        restart(false);

        run("templateSend", opts("exchange", "ex", "routingKey", "rk"));
        run("listener", opts("exchange", "", "routingKey", "q", "queue", "q"));
        assertEquals(0, spans("send").size() + spans("process").size());
        assertEquals(Collections.singletonMap("[rabbitmq, send, ex, null, null]", 1L), series(SENT));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 1L), series(CONSUMED));
    }
}
