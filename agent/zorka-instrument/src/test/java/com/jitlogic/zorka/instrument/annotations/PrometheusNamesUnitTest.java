package com.jitlogic.zorka.instrument.annotations;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * No annotation can make the Prometheus text invalid: one repeated label or malformed name costs the whole scrape, and
 * with it all metrics of the JVM.
 */
public class PrometheusNamesUnitTest extends AnnotationsTestBase {

    private static final Pattern SAMPLE = Pattern.compile("([a-zA-Z_:][a-zA-Z0-9_:]*)(?:\\{(.*)})? (\\S+)");
    private static final Pattern LABEL = Pattern.compile("([a-zA-Z_][a-zA-Z0-9_]*)=\"((?:[^\"\\\\]|\\\\.)*)\"(?:,|$)");

    /** Reads the text as Prometheus does. */
    private static void assertValid(List<String> lines) {
        Set<String> series = new HashSet<String>();
        Set<String> types = new HashSet<String>();
        for (String l : lines) {
            if (l.startsWith("#")) {
                assertTrue("type repeated: " + l, !l.startsWith("# TYPE ") || types.add(l.split(" ")[2]));
                continue;
            }
            Matcher sample = SAMPLE.matcher(l);
            assertTrue("malformed: " + l, sample.matches());
            Set<String> names = new HashSet<String>();
            Set<String> labels = new HashSet<String>();
            if (sample.group(2) != null) {
                Matcher label = LABEL.matcher(sample.group(2));
                int end = 0;
                while (label.find() && label.start() == end) {
                    assertTrue("label repeated: " + l, names.add(label.group(1)));
                    labels.add(label.group());
                    end = label.end();
                }
                assertEquals("malformed label: " + l, sample.group(2).length(), end);
            }
            assertTrue("series repeated: " + l, series.add(sample.group(1) + labels));
        }
    }

    private void callAll() {
        try {
            call("PrometheusNames", "errorType");
            fail("thrown");
        } catch (IllegalStateException e) {
            // the application's
        }
        for (String m : Arrays.asList("errorTypeAttr", "repeated", "repeatedAttr", "bucket", "bucketAttr",
            "agentAttribute", "nameLabel", "digitLabel", "digit", "same", "histogram")) {
            call("PrometheusNames", m);
        }
    }

    /** The service is an attribute of the agent, which the output puts on every sample. */
    private void startWithService() {
        start(false, "agent.attrs.local.service", "s", "metrics.attr.set.local.service", "s");
    }

    @Test
    public void textIsValid() {
        startWithService();
        callAll();
        List<String> lines = scrape.collected();
        assertValid(lines);

        List<String> samples = new ArrayList<String>();
        for (String l : lines) {
            if (!l.startsWith("#") && !l.contains("_bucket{") && !l.contains("_sum{")
                && (l.startsWith("names_") || l.contains("3ds"))) {
                samples.add(l.replace("local_service=\"s\"", "").replace("{,", "{"));
            }
        }
        Collections.sort(samples);
        assertEquals(String.join("\n", Arrays.asList(
            "checks_3ds_total{} 1",
            "names_agent_total{} 1",
            "names_bucket_attr_seconds_count{} 1",
            "names_bucket_seconds_count{} 1",
            "names_digit_total{v2=\"y\"} 1",
            "names_error_attr_total{} 1",
            "names_error_seconds_count{error_type=\"java.lang.IllegalStateException\"} 1",
            "names_name_total{} 1",
            "names_no_bucket_total{le=\"x\"} 1",
            "names_repeated_attr_total{order_id=\"attr\"} 1",
            "names_repeated_total{order_id=\"1\"} 1",
            "names_same_not_total{} 1",
            "names_same_total{} 1",
            "names_time_seconds_count{} 1",
            "names_time_seconds_max{} 5.0")), String.join("\n", samples));
    }

    private static String line(String annotation, String method, String reason) {
        return "Annotation " + annotation + " of " + PACKAGE + "PrometheusNames." + method + "() is skipped: " + reason;
    }

    @Test
    public void eachGivesOneWarning() {
        startWithService();
        callAll();
        String digit = "the name begins with a digit, which Prometheus does not allow";
        assertEquals(String.join("\n", Arrays.asList(
            line("@Label(\"error_type\") in @Timed(\"names.error\")", "errorType", "the label 'error_type' is reserved"),
            line("@Attr(\"error-type\")", "errorTypeAttr", "the label 'error-type' is reserved"),
            line("@Label(\"order_id\") in @Counter(\"names.repeated\")", "repeated",
                "the metric already has a label 'order.id', which is the same in Prometheus"),
            line("@Label(\"order-id\") in @Counter(\"names.repeated.attr\")", "repeatedAttr",
                "the metric already has a label 'order.id', which is the same in Prometheus"),
            line("@Label(\"le\") in @Timed(\"names.bucket\")", "bucket", "the label 'le' is reserved"),
            line("@Attr(\"le\")", "bucketAttr", "the label 'le' is reserved"),
            line("@Label(\"local_service\") in @Counter(\"names.agent\")", "agentAttribute",
                "the label 'local_service' is reserved"),
            line("@Label(\"__name__\") in @Counter(\"names.name\")", "nameLabel", "the label '__name__' is reserved"),
            line("@Label(\"9ds\") in @Counter(\"names.digit\")", "digitLabel", digit),
            line("@Counter(\"3ds.checks\")", "digit", digit),
            line("@Counter(\"names_same\")", "same", "the metric 'names.same' already has this name in Prometheus"),
            line("@Counter(\"names.same.total\")", "same", "the metric 'names.same' already has this name in Prometheus"),
            line("@Gauge(\"names.time.seconds.bucket\")", "histogram",
                "the metric 'names.time' already has this name in Prometheus"),
            line("@Gauge(\"names.time.seconds.count\")", "histogram",
                "the metric 'names.time' already has this name in Prometheus"),
            line("@Gauge(\"names.time.seconds\")", "histogram",
                "the metric 'names.time' already has this name in Prometheus"))),
            String.join("\n", warnings()));
        assertEquals("nothing else is logged", 15, problems().size());
    }
}
