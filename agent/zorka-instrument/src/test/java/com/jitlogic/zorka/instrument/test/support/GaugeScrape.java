package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.HttpTextEndpoint;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;

import javax.management.MBeanServerBuilder;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * Prometheus text and collection cycles of a fixture started with Modules {@code metrics} and properties
 * {@code metrics=yes}, {@code prometheus=yes} ({@link #props}): replaces the task scheduler by the test one for the
 * life of the object; {@link #close} restores it (call it after the fixture's own close).
 */
public final class GaugeScrape {

    private final TaskScheduler saved = TaskScheduler.instance();
    private final TestTaskScheduler scheduler = TestTaskScheduler.instance();
    private HttpTextEndpoint endpoint;

    /** Properties a fixture needs for {@link #attach}. */
    public static InstrumentFixture.Builder props(InstrumentFixture.Builder b) {
        return b.prop("metrics", "yes").prop("prometheus", "yes").prop("zorka.mbs.autoregister", "no")
            .prop("metrics.attr.exclude", "host");
    }

    /** Adds the Prometheus output of a started fixture. */
    public void attach(InstrumentFixture f) {
        ZorkaLib zorka = f.agent().getZorkaLib();
        zorka.registerMbs("java", new MBeanServerBuilder().newMBeanServer("test", null, null));
        PerfMonLib perfmon = f.agent().getPerfMonLib();
        Map<String, String> cattr = zorka.mapCfg("metrics.attr.set");
        endpoint = perfmon.httpTextEndpoint("/metrics", 20000, "\n");
        f.agent().getTracerLib().output(perfmon.prometheusPushOutput(zorka.mapCfg("prometheus"), cattr,
            perfmon.attrFilter(cattr, zorka.listCfg("metrics.attr.include"), zorka.listCfg("metrics.attr.exclude")),
            perfmon.sampleFilter(zorka.mapCfg("metrics.filter.include"), zorka.mapCfg("metrics.filter.exclude")),
            endpoint));
    }

    /** One collection cycle. */
    public void cycle() {
        scheduler.runCycle("*");
    }

    /** @return the non-empty lines of the Prometheus text */
    public List<String> scrape() {
        String text = endpoint.handle(HttpMessage.GET("/metrics")).getBodyAsString();
        List<String> lines = new ArrayList<String>();
        for (String l : text.split("\n")) {
            if (!l.isEmpty()) {
                lines.add(l);
            }
        }
        return lines;
    }

    /** @return the Prometheus text after a collection cycle */
    public List<String> collected() {
        cycle();
        return scrape();
    }

    /** @return the value of a sample after a collection cycle; 0 without the series */
    public double value(String name, String... labels) {
        List<String> lines = containing(collected(), name + "{");
        for (String label : labels) {
            lines = containing(lines, label);
        }
        return lines.isEmpty() ? 0 : sample(lines, name, labels);
    }

    public static List<String> containing(List<String> lines, String part) {
        List<String> res = new ArrayList<String>();
        for (String l : lines) {
            if (l.contains(part)) {
                res.add(l);
            }
        }
        return res;
    }

    /** @return the value of the one sample line that starts with the name and contains every label pair */
    public static double sample(List<String> lines, String name, String... labels) {
        List<String> found = new ArrayList<String>();
        for (String l : lines) {
            if (l.startsWith(name + "{") && Arrays.stream(labels).allMatch(l::contains)) {
                found.add(l);
            }
        }
        assertEquals(name + " " + Arrays.toString(labels) + " in " + lines, 1, found.size());
        String l = found.get(0);
        return Double.parseDouble(l.substring(l.lastIndexOf(' ') + 1));
    }

    /** Restores the task scheduler. */
    public void close() throws Exception {
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, saved);
    }
}
