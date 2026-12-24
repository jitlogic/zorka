package com.jitlogic.zorka.instrument.annotations;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Every mistake gives one warning that says what and where, and costs only the annotation that has it. */
public class MistakesUnitTest extends AnnotationsTestBase {

    private static final String ORDER = "com.example.annotatedtypes.Order";

    /** Method with its parameter types: annotation, then the reason. */
    private static final Map<String, String[]> EXPECTED = new LinkedHashMap<String, String[]>();

    private static void expect(String method, String annotation, String reason) {
        EXPECTED.put(method, new String[] {annotation, reason});
    }

    static {
        String at = "'result', 'error' and 'time' are not known when the method is entered";
        String span = "a SPAN value of a method with @Trace can't use 'result', 'error' or 'time': it is written before the "
            + "span of the method begins";
        expect("unknownName(" + ORDER + ")", "@Attr(\"bad\")",
            "unknown name 'ordr' at 3 in \"${ordr.status}\" (known: arg1, error, order, time)");
        expect("unknownNameOnParameter(int, " + ORDER + ")", "@Attr(\"bad\") of parameter 2",
            "unknown name 'result' at 13 in \"${arg.id} ${result}\" (known: arg, arg1, arg2, error, i, order, time)");
        expect("argOnMethod(" + ORDER + ")", "@Attr(\"bad\")",
            "unknown name 'arg' at 3 in \"${arg}\" (known: arg1, error, order, time)");
        expect("selfOfStatic()", "@Attr(\"bad\")", "unknown name 'self' at 3 in \"${self}\" (known: error, time)");
        expect("spaces(" + ORDER + ")", "@Attr(\"bad\")",
            "unknown name ' order' at 3 in \"${ order.id }\" (known: arg1, error, order, time)");
        expect("unclosed(" + ORDER + ")", "@Attr(\"bad\")", "unclosed ${ at 1 in \"${order.id\"");
        expect("malformedCondition(" + ORDER + ")", "@Counter(\"mistakes.condition\")",
            "unexpected '=' at 13 in \"${order.id} = 'x'\"");
        expect("malformedNumber(" + ORDER + ")", "@Counter(\"mistakes.number\")", null);
        expect("gaugeOfVoid(" + ORDER + ")", "@Gauge(\"mistakes.gauge\")",
            "unknown name 'result' at 3 in \"${result}\" (known: arg1, error, order, time)");
        expect("unknownTraceType()", "@Trace(\"bad\")", "unknown Trace Type 'batch' (known: http, db, messaging, rpc, "
            + "graphql, websocket, job, async, integration, mail, startup, spring, breaker, app)");
        expect("resultInOperation()", "@Trace(\"placed ${result}\")", at);
        expect("errorInTraceCondition()", "@Trace(\"bad\")", at);
        expect("timeInTraceCondition()", "@Trace(\"bad\")", at);
        expect("malformedFailure()", "@Failure(when = \"true\")",
            "unknown name 'nobody' at 3 in \"${nobody}\" (known: error, time)");
        expect("malformedFailureCondition()", "@Failure(when = \"${result.status == 'REJECTED'\")",
            "unclosed ${ at 1 in \"${result.status == 'REJECTED'\"");
        expect("resultOfVoid()", "@Attr(\"bad\")", "a void method has no result, 'expr' is needed");
        expect("labelWithoutMetric()", "@Attr(\"bad\")", "METRICS needs a @Timed, @Counter or @Gauge on the same method");
        expect("emptyAttribute()", "@Attr(\"\")", "the name is empty");
        expect("emptyMetric()", "@Timed(\"\")", "the name is empty");
        expect("reservedLabel()", "@Label(\"error.type\") in @Counter(\"mistakes.reserved\")",
            "the label 'error.type' is reserved");
        expect("reservedAttr()", "@Attr(\"error.type\")", "the label 'error.type' is reserved");
        expect("repeatedLabel()", "@Label(\"l\") in @Counter(\"mistakes.repeated\")",
            "the metric already has a label 'l'");
        expect("labelRepeatsAttr()", "@Label(\"l\") in @Counter(\"mistakes.repeated.attr\")",
            "the metric already has a label 'l'");
        expect("emptyLabel()", "@Label(\"\") in @Counter(\"mistakes.empty.label\")", "the name is empty");
        expect("malformedLabel()", "@Label(\"l\") in @Counter(\"mistakes.label\")",
            "unknown name 'x' at 3 in \"${x}\" (known: error, time)");
        expect("declaredDifferently()", "@Counter(\"mistakes.first\")",
            "metric 'mistakes.first' is already declared elsewhere with unit '1', not '{item}'");
        expect("resultToSpanOfTrace(" + ORDER + ")", "@Attr(\"order.status\")", span);
        expect("rawResultToSpanOfTrace()", "@Attr(\"raw\")", span);
    }

    private static List<Method> methods(Class<?> c) {
        List<Method> ret = new ArrayList<Method>();
        for (Method m : c.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(m.getModifiers())) {
                ret.add(m);
            }
        }
        return ret;
    }

    private Object[] arguments(Method m) {
        Object[] ret = new Object[m.getParameterTypes().length];
        for (int i = 0; i < ret.length; i++) {
            ret[i] = m.getParameterTypes()[i] == int.class ? (Object) 1 : new Order("o1", "NEW");
        }
        return ret;
    }

    @Test
    public void eachMistakeGivesOneWarningWithPlaceAndReason() throws Exception {
        start();
        app.loadClass(PACKAGE + "Mistakes");
        List<String> actual = new ArrayList<String>(warnings());
        List<String> missing = new ArrayList<String>();
        for (Map.Entry<String, String[]> e : EXPECTED.entrySet()) {
            String reason = e.getValue()[1];
            String line = "Annotation " + e.getValue()[0] + " of " + PACKAGE + "Mistakes." + e.getKey() + " is skipped: "
                + (reason != null ? reason : "");
            boolean found = false;
            for (String a : actual) {
                if (reason != null ? a.equals(line) : a.startsWith(line) && a.contains("\"many\"")) {
                    actual.remove(a);
                    found = true;
                    break;
                }
            }
            if (!found) {
                missing.add(line);
            }
        }
        assertEquals("not expected: " + actual, Collections.emptyList(), missing);
        assertEquals(Collections.emptyList(), actual);
        assertEquals("nothing else is logged", EXPECTED.size(), problems().size());
    }

    @Test
    public void warningsAreNotRepeatedByAnotherLoaderNorByCalls() throws Exception {
        start();
        for (int i = 0; i < 3; i++) {
            Class<?> c = app.loadClass(PACKAGE + "Mistakes");
            for (Method m : methods(c)) {
                traced("Mistakes", m.getName(), arguments(m));
            }
            app = new TransformingLoader(f.agent(), PACKAGE);
        }
        assertEquals(EXPECTED.size(), problems().size());
    }

    @Test
    public void sameWarningsWithTheTracerOff() throws Exception {
        start(false);
        app.loadClass(PACKAGE + "Mistakes");
        assertEquals(EXPECTED.size(), warnings().size());
    }

    @Test
    public void otherAnnotationsOfTheMethodStillWork() throws Exception {
        start();
        int checked = 0;
        for (Method m : methods(app.loadClass(PACKAGE + "Mistakes"))) {
            traced("Mistakes", m.getName(), arguments(m));
            TraceRecord outer = spans("outer").get(checked++);
            Map<String, Object> attrs = m.getName().endsWith("SpanOfTrace")
                ? attrs(spans("app").get(spans("app").size() - 1)) : attrs(method(outer, m.getName()));
            attrs.remove("app.operation");
            assertEquals(m.getName(), map("ok", "yes"), attrs);
            assertEquals(m.getName(), map(), attrs(outer));
        }
        assertTrue("methods: " + checked, checked >= EXPECTED.size());
        assertEquals("no Span of a skipped @Trace", 2, spans("app").size());
    }

    @Test
    public void metricWithoutTheLabelThatHasTheMistake() throws Exception {
        start(false);
        for (String m : Arrays.asList("reservedLabel", "reservedAttr", "repeatedLabel", "labelRepeatsAttr", "emptyLabel",
            "malformedNumber", "nameLeftFree",
            "malformedLabel", "sameMetricWithoutMistake", "declaredFirst", "declaredDifferently")) {
            call("Mistakes", m, m.equals("malformedNumber") ? new Object[] {null} : new Object[0]);
        }
        List<String> lines = GaugeScrape.containing(scrape.collected(), "mistakes_");
        List<String> samples = new ArrayList<String>();
        for (String l : lines) {
            if (!l.startsWith("#")) {
                samples.add(l);
            }
        }
        Collections.sort(samples);
        assertEquals(Arrays.asList(
            "mistakes_empty_label_total 1",
            "mistakes_first_total 1",
            "mistakes_label_total{good=\"g\",l=\"l\"} 1",
            "mistakes_label_total{good=\"g\"} 1",
            "mistakes_number_bytes_total 1",
            "mistakes_repeated_attr_total{l=\"attr\"} 1",
            "mistakes_repeated_total{l=\"first\"} 1",
            "mistakes_reserved_attr_total 1",
            "mistakes_reserved_total 1"), samples);
    }
}
