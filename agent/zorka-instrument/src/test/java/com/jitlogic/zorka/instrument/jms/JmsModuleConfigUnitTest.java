package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.core.mod.MetricDeclaration;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Keys of the {@code jms} Module: the obsolete ones warn once, {@code jms.instrument = no} switches all off. */
public class JmsModuleConfigUnitTest {

    private static final List<String> PROBES = Arrays.asList("JAKARTA_JMS_LISTENER", "JAKARTA_JMS_PRODUCER_SEND",
        "JAKARTA_JMS_RECEIVE", "JAKARTA_JMS_SEND", "JAKARTA_JMS_SEND_TO", "JAVAX_JMS_LISTENER",
        "JAVAX_JMS_PRODUCER_SEND", "JAVAX_JMS_RECEIVE", "JAVAX_JMS_SEND", "JAVAX_JMS_SEND_TO",
        "SPRING_JMS_SESSION_LISTENER");

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(String... props) {
        if (fixture != null) {
            fixture.close();
        }
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(true).modules("jms");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private Set<String> probes() {
        return new TreeSet<String>(fixture.sdefs().keySet());
    }

    private List<String> metrics() {
        List<String> ret = new ArrayList<String>();
        for (ModuleSlot slot : fixture.slots()) {
            for (MetricDeclaration d : slot.metrics()) {
                ret.add(d.definition().otelName() + " group=" + d.group());
            }
        }
        return ret;
    }

    @Test
    public void everyProbeIsRegisteredInGroupJmsWithItsGuard() {
        start();

        assertEquals(new TreeSet<String>(PROBES), probes());
        for (String p : PROBES) {
            SpyDefinition sdef = (SpyDefinition) fixture.sdefs().get(p);
            assertEquals(p, "jms", sdef.getGroup());
            String guard = p.endsWith("LISTENER") ? "jms.process" : p.endsWith("RECEIVE") ? "jms.receive" : "jms.send";
            assertEquals(p, guard, sdef.getGuard());
        }
        assertEquals(metrics().toString(), 4, metrics().size());
        for (String m : metrics()) {
            assertTrue(m, m.endsWith(" group=jms"));
        }
    }

    @Test
    public void instrumentNoRegistersNoProbeAndNoMetric() {
        start("jms.instrument", "no");

        assertEquals(new TreeSet<String>(), probes());
        assertEquals(new ArrayList<String>(), metrics());
    }

    @Test
    public void obsoleteKeysWarnOnceEachAndChangeNothing() {
        for (String key : new String[]{"jms", "jms.generic", "jms.trace", "jms.trace.time", "jms.trace.comms",
            "jms.stats"}) {
            try (LogCapture log = LogCapture.start()) {
                start(key, "time".equals(key.substring(key.lastIndexOf('.') + 1)) ? "5" : "no");

                assertEquals(key, new TreeSet<String>(PROBES), probes());
                List<String> w = new ArrayList<String>();
                for (String l : log.lines(ZorkaLogLevel.WARN)) {
                    if (l.contains("'" + key + "'")) {
                        w.add(l);
                    }
                }
                assertEquals(key + ": " + w, 1, w.size());
                assertTrue(w.get(0), w.get(0).contains("is obsolete and ignored"));
                assertTrue(w.get(0), w.get(0).contains("jms.instrument"));
            }
        }
    }

    @Test
    public void obsoleteStatsMBeanKeyWarnsOnce() {
        try (LogCapture log = LogCapture.start()) {
            start("jms.stats.mbean", "zorka:type=ZorkaStats,name=Mine");

            List<String> w = new ArrayList<String>();
            for (String l : log.lines(ZorkaLogLevel.WARN)) {
                if (l.contains("jms.stats.mbean")) {
                    w.add(l);
                }
            }
            assertEquals(w.toString(), 1, w.size());
            assertTrue(w.get(0), w.get(0).contains("is obsolete and ignored"));
        }
    }
}
