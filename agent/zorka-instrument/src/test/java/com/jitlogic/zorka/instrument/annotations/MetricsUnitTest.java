package com.jitlogic.zorka.instrument.annotations;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.io.EOFException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@code @Timed}, {@code @Counter}, {@code @Gauge} and their labels, in the Prometheus text. */
public class MetricsUnitTest extends AnnotationsTestBase {

    /** Calls the method; an exception must be the very one it is given. */
    private void run(String method, Object... args) {
        Object last = args[args.length - 1];
        try {
            assertEquals(last, call("Metered", method, args));
        } catch (RuntimeException e) {
            assertSame(last, e == last ? e : e.getCause());
        }
    }

    /** The samples of a metric as "{labels} value", with "{}" for no labels. */
    private List<String> all(String metric) {
        List<String> ret = new ArrayList<String>();
        for (String l : scrape.collected()) {
            if (l.startsWith(metric + "{")) {
                ret.add(l.substring(metric.length()));
            } else if (l.startsWith(metric + " ")) {
                ret.add("{}" + l.substring(metric.length()));
            }
        }
        Collections.sort(ret);
        return ret;
    }

    /** The value of the one sample of a metric without labels. */
    private double value(String metric) {
        List<String> all = all(metric);
        assertEquals(all.toString(), 1, all.size());
        assertTrue(all.get(0), all.get(0).startsWith("{} "));
        return Double.parseDouble(all.get(0).substring(3));
    }

    private static List<String> lines(String... lines) {
        return Arrays.asList(lines);
    }

    @Test
    public void timedCountsCallsDurationAndErrorsByType() {
        start(false);
        run("timed", "x");
        run("timed", "y");
        run("timed", new IllegalStateException("z"));
        assertEquals(lines("{error_type=\"java.lang.IllegalStateException\"} 1", "{} 2"),
            all("app_work_duration_seconds_count"));
        call("Metered", "sleep", 30L);
        double seconds = value("app_sleep_seconds_sum");
        assertTrue("seconds: " + seconds, seconds >= 0.03 && seconds < 10);
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void outcomeSelectsTheCalls() {
        start(false);
        run("outcomes", "OK");
        assertEquals(lines("{} 1.0"), all("app_good_gauge_ratio"));
        assertEquals(lines(), all("app_bad_gauge_ratio"));
        run("outcomes", "REJECTED");
        assertEquals(lines("{} 1.0"), all("app_bad_gauge_ratio"));
        run("outcomes", new EOFException("ignored"));
        run("outcomes", new IllegalStateException("not ignored"));
        String type = "{error_type=\"java.lang.IllegalStateException\"} 1";
        assertEquals(lines(type, "{error_type=\"rejected\"} 1", "{} 2"), all("app_any_seconds_count"));
        assertEquals(lines("{} 2"), all("app_good_seconds_count"));
        assertEquals(lines(type, "{error_type=\"rejected\"} 1"), all("app_bad_seconds_count"));
        assertEquals(lines("{} 4"), all("app_any_count_total"));
        assertEquals(lines("{} 2"), all("app_good_count_total"));
        assertEquals(lines("{} 2"), all("app_bad_count_total"));
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void addedNumbersAreRoundedAndBadOnesNotCounted() {
        start(false);
        Object[][] cases = { // number, total after it
            {null, null}, {-1, null}, {-0.4, null}, {Double.NaN, null}, {0.4, 0L}, {0.5, 1L}, {2.5, 4L}, {7, 11L},
            {-3L, 11L}, {new BigDecimal("8.6"), 20L}};
        for (Object[] c : cases) {
            call("Metered", "add", c[0]);
            assertEquals("after " + c[0], c[1] == null ? lines() : lines("{} " + c[1]), all("app_added_total"));
        }
    }

    @Test
    public void unitsAndArithmetic() {
        start(false);
        call("Metered", "items", new Order("o1", "NEW"));
        assertEquals(lines("{} 2"), all("app_items_total"));
        assertEquals(lines("{} 200"), all("app_bytes_total"));
    }

    @Test
    public void gaugeKeepsTheLastNumber() {
        start(false);
        run("gauge", 5);
        assertEquals(5, value("app_level_ratio"), 0);
        assertEquals(10, value("app_level_twice"), 0);
        run("gauge", 200.5);
        assertEquals(200.5, value("app_level_ratio"), 0);
        assertEquals("not when 'when' is false", 10, value("app_level_twice"), 0);
        run("gauge", "text");
        run("gauge", new IllegalStateException("no result"));
        assertEquals(200.5, value("app_level_ratio"), 0);
    }

    @Test
    public void parametersAreReadAtEntryUnlessTheExpressionNeedsTheEnd() {
        start(false);
        call("Metered", "change", new Order("o1", "NEW"));
        assertEquals(lines("{status=\"NEW\"} 3"), all("app_entry_total"));
        assertEquals(lines("{status=\"CHANGED CHANGED\"} 1"), all("app_exit_total"));
        assertEquals(lines(), all("app_timed_long_seconds_count"));
        assertEquals(lines("{} 1"), all("app_timed_short_seconds_count"));
    }

    @Test
    public void labelsWithoutAValueAreLeftOut() {
        start(false);
        call("Metered", "labelled", 7, "yes");
        assertEquals(lines("{answer=\"yes\",answer_length=\"3\",kind=\"_OTHER\",number=\"7\",zone=\"z\"} 1"),
            all("app_labelled_seconds_count"));
        assertEquals(lines("{answer_length=\"3\",number=\"7\"} 1"), all("app_labelled_count_total"));
        try {
            call("Metered", "labelled", 8, new IllegalStateException("no"));
            fail("thrown");
        } catch (IllegalStateException e) {
            assertEquals("no", e.getMessage());
        }
        assertEquals(1, all("app_labelled_seconds_count").stream().filter(l -> l.contains("problem=\"no\"")
            && l.contains("number=\"8\"") && !l.contains("answer")).count());
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void allowedValuesOnlyAndTracesGetTheRealOne() {
        start();
        for (String v : lines("a", "b", "c", "d")) {
            traced("Metered", "kinds", v);
        }
        assertEquals(lines("{kind=\"_OTHER\",kind_attr=\"_OTHER\"} 2", "{kind=\"a\",kind_attr=\"a\"} 1",
            "{kind=\"b\",kind_attr=\"_OTHER\"} 1"), all("app_kinds_total"));
        assertEquals(lines("{kind_attr=\"_OTHER\"} 3", "{kind_attr=\"a\"} 1"), all("app_kinds_too_total"));
        assertEquals(map("kind.attr", "d"), attrs(method(spans("outer").get(3), "kinds")));
    }

    @Test
    public void allowedValuesTakeNoPlaceInTheLimit() {
        start(false, "annotations.label.values.max", "2");
        for (String v : lines("a", "b", "c", "d")) {
            call("Metered", "mixedAllowed", v);
        }
        for (String v : lines("x", "y", "z")) {
            call("Metered", "mixedLimited", v);
        }
        assertEquals(lines("{v=\"_OTHER\"} 2", "{v=\"a\"} 1", "{v=\"b\"} 1", "{v=\"c\"} 1", "{v=\"x\"} 1", "{v=\"y\"} 1"),
            all("app_mixed_total"));
    }

    @Test
    public void emptyErrorTypeIsOther() {
        start(false);
        run("typed", "");
        assertEquals(lines("{error_type=\"_OTHER\"} 1"), all("app_typed_seconds_count"));
    }

    @Test
    public void distinctValuesAreLimitedPerLabel() {
        start(false, "annotations.label.values.max", "2");
        for (String v : lines("one", "two", "three", "four", "one")) {
            call("Metered", "values", v);
        }
        assertEquals(lines("{v=\"_OTHER\"} 2", "{v=\"one\"} 2", "{v=\"two\"} 1"), all("app_values_total"));
        for (String v : lines("OK", "x", "y", "z", "x", "")) {
            run("typed", v);
        }
        run("typed", new IllegalStateException());
        assertEquals(lines("{error_type=\"_OTHER\"} 3", "{error_type=\"x\"} 2", "{error_type=\"y\"} 1", "{} 1"),
            all("app_typed_seconds_count"));
    }

    @Test
    public void fiftyValuesAreKeptByDefault() {
        start(false);
        for (int i = 0; i < 60; i++) {
            call("Metered", "values", "v" + i);
        }
        assertEquals(51, all("app_values_total").size());
        assertEquals(10, scrape.value("app_values_total", "v=\"_OTHER\""), 0);
    }

    @Test
    public void methodsAndLoadersShareAMetricWhateverTheOrderOfItsLabels() {
        start(false);
        call("Metered", "sharedOne");
        call("Metered", "sharedTwo");
        app = new TransformingLoader(f.agent(), PACKAGE);
        call("Metered", "sharedOne");
        assertEquals(lines("{a=\"2\",b=\"1\"} 3"), all("app_shared_total"));
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void nestedCallsAreEachCounted() {
        start(false);
        assertEquals(24, call("Metered", "recursive", 4));
        assertEquals(lines("{} 5"), all("app_calls_total"));
        assertEquals(lines("{} 5"), all("app_fact_seconds_count"));
    }

    @Test
    public void privateOverloadedAndDefaultMethods() {
        start(false);
        call("Metered", "instance");
        assertEquals(lines("{who=\"me\"} 1"), all("app_hidden_total"));
        assertEquals(lines("{} 1"), all("app_overload_int_total"));
        assertEquals(lines("{} 1"), all("app_overload_text_total"));
        assertEquals(lines("{} 1"), all("app_by_default_seconds_count"));
    }

    @Test
    public void zabbixKeysAreThoseOfTheFamily() {
        start(false);
        call("Metered", "sleep", 1L);
        run("timed", "x");
        call("Metered", "labelled", 7, "yes");
        call("Metered", "families", "x");
        scrape.cycle();
        assertEquals("1", String.valueOf(f.zabbix("counted.count[]")));
        assertEquals(7, Double.parseDouble(String.valueOf(f.zabbix("gauged.value[\"x\"]"))), 0);
        assertEquals("1", String.valueOf(f.zabbix("app.sleep.calls[]")));
        assertEquals("without .duration", "1", String.valueOf(f.zabbix("app.work.calls[]")));
        assertEquals("labels sorted by name", "1",
            String.valueOf(f.zabbix("labelled.calls[\"yes\",\"3\",\"_OTHER\",\"7\",\"\",\"z\"]")));
    }

    @Test
    public void withTheTracerTheMethodIsInTheCallTree() {
        start("tracer.exclude", PACKAGE + "**");
        traced("Metered", "onlyCounted");
        assertEquals(lines("onlyCounted"), methods(onlySpan("outer")));
        assertEquals(lines("{} 1"), all("app_traced_too_total"));
    }
}
