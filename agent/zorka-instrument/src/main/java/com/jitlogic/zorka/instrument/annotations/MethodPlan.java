package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.api.AnnotatedMethod;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.instrument.agent.MetricsModule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

/**
 * The work of {@link MethodPlanner} for one method: checks its annotations, reports the mistakes and collects the
 * outputs of the good ones. An annotation with a mistake is left out alone, with one warning about its first mistake.
 */
final class MethodPlan {

    /** Ending of a metric name that is not in its Zabbix keys. */
    private static final String DURATION = ".duration";

    private final MethodPlanner planner;
    private final Spy spy;
    private final MethodNames names;
    private final String definitionName;

    /** Annotations of the method, then those of each parameter. */
    private final List<List<Members>> annotations = new ArrayList<List<Members>>();

    /** The method has {@code @TracePoint}, which every annotation without a mistake implies. */
    private boolean tracePoint;

    private int slots;
    private MethodProbe.SpanRule span;
    private final List<MethodProbe.SpanAttr> spanAttrs = new ArrayList<MethodProbe.SpanAttr>();
    private final List<MethodProbe.TraceAttr> traceAttrs = new ArrayList<MethodProbe.TraceAttr>();
    private final List<FailureRules.Rule> failureRules = new ArrayList<FailureRules.Rule>();
    private final Set<String> ignored = new HashSet<String>();
    private final List<MetricOutput> metrics = new ArrayList<MetricOutput>();

    /** Labels of every metric of the method, from {@code @Attr}. */
    private final Map<String, MetricOutput.LabelSource> labels = new HashMap<String, MetricOutput.LabelSource>();

    MethodPlan(MethodPlanner planner, AnnotatedMethod method) {
        this.planner = planner;
        this.spy = planner.spy;
        this.names = new MethodNames(method);
        this.definitionName = "ANNOTATIONS " + method.className() + "." + method.methodName();
        annotations.add(Members.of(method.annotations()));
        this.tracePoint = !onMethod("TracePoint").isEmpty() || (method.access() & Spy.AC_PUBLIC) != 0
            && !ofType("TracePoint", Members.of(method.classAnnotations())).isEmpty();
        for (int i = 0; i < names.parameters(); i++) {
            annotations.add(Members.of(method.parameterAnnotations(i)));
        }
    }

    private static List<Members> ofType(String type, List<Members> list) {
        List<Members> ret = new ArrayList<Members>();
        for (Members m : list) {
            if (m.type().equals(type)) {
                ret.add(m);
            }
        }
        return ret;
    }

    private List<Members> onMethod(String type) {
        return ofType(type, annotations.get(0));
    }

    /** Reads one annotation; throws at its first mistake. */
    private interface Reader {
        void read(Members m, int parameter);
    }

    private void read(String type, int parameter, Reader reader) {
        for (Members m : ofType(type, annotations.get(parameter + 1))) {
            try {
                reader.read(m, parameter);
                tracePoint = true;
            } catch (Throwable e) {
                skipped(m.toString(), parameter, e);
            }
        }
    }

    /** @return the definition, null when there is nothing to do for the method */
    SpyDefinition definition() {
        read("Trace", -1, (m, parameter) -> trace(m)); // first: what @Attr may do depends on it
        for (int parameter = -1; parameter < names.parameters(); parameter++) {
            read("Attr", parameter, this::attr);
        }
        read("Failure", -1, (m, parameter) -> failure(m));
        for (SharedMetrics.Kind kind : SharedMetrics.Kind.values()) {
            read(kind.type(), -1, (m, parameter) -> metric(kind, m));
        }

        if (!planner.tracing) { // checked above all the same
            span = null;
            spanAttrs.clear();
            traceAttrs.clear();
        }
        if (span == null && spanAttrs.isEmpty() && traceAttrs.isEmpty() && metrics.isEmpty()) {
            return tracePoint && planner.tracing ? spy.instance(definitionName) : null;
        }
        return build();
    }

    /** One warning; anything but the exception for mistakes is shown with its class. */
    private void skipped(String annotation, int parameter, Throwable reason) {
        planner.warnings.skipped(annotation, (parameter >= 0 ? "parameter " + (parameter + 1) + " of " : "") + names,
            reason instanceof IllegalArgumentException && reason.getMessage() != null ? reason.getMessage()
                : reason.toString());
    }

    private static IllegalArgumentException mistake(String text) {
        return new IllegalArgumentException(text);
    }

    // ---- annotations -------------------------------------------------------------------------------------------

    private void trace(Members m) {
        String type = m.text("type");
        if (!TraceTypes.ALL.contains(type)) {
            throw mistake("unknown Trace Type '" + type + "' (known: " + String.join(", ", TraceTypes.ALL) + ")");
        }
        Set<String> known = new HashSet<String>(names.known(-1));
        known.add("result"); // for a better message than that it is unknown
        String when = m.text("when");
        Value condition = when.isEmpty() ? null : condition(when, known);
        Value operation = text(m.text("value"), -1, known);
        for (Value v : Arrays.asList(operation, condition)) {
            if (v != null && v.atExit()) {
                throw mistake("'result', 'error' and 'time' are not known when the method is entered");
            }
        }
        long ms = m.number("minDurationMs");
        span = new MethodProbe.SpanRule(type, ms < 0 ? -1 : TimeUnit.MILLISECONDS.toNanos(ms), condition, operation,
            planner.spanIds, planner.spanCommon);
    }

    private void failure(Members m) {
        String when = m.text("when");
        String type = m.text("type");
        Value typeValue = type.isEmpty() ? null : text(type, -1, names.known(-1));
        if (!when.isEmpty()) {
            failureRules.add(new FailureRules.Rule(condition(when, names.known(-1)), typeValue));
        }
        ignored.addAll(m.texts("ignore"));
    }

    private void attr(Members m, int parameter) {
        String name = m.text("value");
        String expr = m.text("expr");
        List<String> to = m.texts("to");
        if (name.isEmpty()) {
            throw mistake("the name is empty");
        }
        if (to.contains("METRICS")) {
            if (!hasMetric()) {
                throw mistake("METRICS needs a @Timed, @Counter or @Gauge on the same method");
            }
            // The name stays when there is a mistake below: without it the metric would differ from the same metric of
            // other methods.
            addLabel(labels, name, new MetricOutput.LabelSource(null, Collections.<String>emptyList()),
                !onMethod("Timed").isEmpty());
        }
        if (expr.isEmpty() && parameter < 0 && names.isVoid()) {
            throw mistake("a void method has no result, 'expr' is needed");
        }
        Value value = expr.isEmpty() ? raw(parameter) : text(expr, parameter, names.known(parameter));
        if (to.contains("SPAN")) {
            if (span != null && value.atExit()) {
                throw mistake("a SPAN value of a method with @Trace can't use 'result', 'error' or 'time': it is written"
                    + " before the span of the method begins");
            }
            spanAttrs.add(new MethodProbe.SpanAttr(planner.tracer.attr(name, MethodProbe.SPAN_FIELD), value));
        }
        if (to.contains("TRACE")) {
            traceAttrs.add(new MethodProbe.TraceAttr(planner.tracer.attrId(name), value));
        }
        if (to.contains("METRICS")) {
            labels.put(name, new MetricOutput.LabelSource(value, m.texts("allow")));
        }
    }

    /** True with any metric annotation: one that was skipped has its own warning. */
    private boolean hasMetric() {
        for (SharedMetrics.Kind kind : SharedMetrics.Kind.values()) {
            if (!onMethod(kind.type()).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static void checkName(String name) {
        if (name.isEmpty()) {
            throw mistake("the name is empty");
        }
        if (name.charAt(0) >= '0' && name.charAt(0) <= '9') {
            throw mistake("the name begins with a digit, which Prometheus does not allow");
        }
    }

    /**
     * Names are compared as Prometheus writes them: a sample that repeats a label makes it reject all metrics of the
     * agent.
     *
     * @param timed the label is for a {@code @Timed}
     */
    private void addLabel(Map<String, MetricOutput.LabelSource> labels, String name, MetricOutput.LabelSource source,
                          boolean timed) {
        checkName(name);
        String written = MetricsModule.prometheusLabel(name);
        if (planner.reservedLabels.contains(written) || timed && written.equals("le")) {
            throw mistake("the label '" + name + "' is reserved");
        }
        for (String other : labels.keySet()) {
            if (MetricsModule.prometheusLabel(other).equals(written)) {
                throw mistake("the metric already has a label '" + other + "'"
                    + (other.equals(name) ? "" : ", which is the same in Prometheus"));
            }
        }
        labels.put(name, source);
    }

    private void metric(SharedMetrics.Kind kind, Members m) {
        // sorted, so that the arguments of Zabbix keys do not depend on which class is loaded first
        Map<String, MetricOutput.LabelSource> all = new TreeMap<String, MetricOutput.LabelSource>(labels);
        for (Members label : m.annotations("labels")) {
            try {
                label(label, all, kind == SharedMetrics.Kind.TIMED);
            } catch (Throwable e) {
                skipped(label + " in " + m, -1, e);
            }
        }

        String name = m.text("value");
        checkName(name);
        String family = m.text("family");
        if (family.isEmpty()) {
            family = name.endsWith(DURATION) && name.length() > DURATION.length()
                ? name.substring(0, name.length() - DURATION.length()) : name;
        }
        String when = m.text("when");
        Value condition = when.isEmpty() ? null : condition(when, names.known(-1));
        Value number = kind == SharedMetrics.Kind.TIMED ? null
            : number(m.text(kind == SharedMetrics.Kind.COUNTER ? "add" : "sample"));
        String unit = kind == SharedMetrics.Kind.TIMED ? "s" : m.text("unit");
        String on = m.text("on");

        SharedMetrics.Metric metric = planner.metrics.declare(kind, name, unit, family,
            new ArrayList<String>(all.keySet())); // last: a metric with a mistake must not take the name
        metrics.add(new MetricOutput(metric, on, condition, number,
            all.values().toArray(new MetricOutput.LabelSource[0])));
    }

    private void label(Members m, Map<String, MetricOutput.LabelSource> all, boolean timed) {
        String name = m.text("value");
        addLabel(all, name, new MetricOutput.LabelSource(null, Collections.<String>emptyList()), timed); // see attr()
        all.put(name, new MetricOutput.LabelSource(text(m.text("expr"), -1, names.known(-1)), m.texts("allow")));
    }

    // ---- values ------------------------------------------------------------------------------------------------

    private Value condition(String text, Set<String> known) {
        Expression e = Expression.parse(text, known, planner.dyn);
        return e.names().isEmpty() ? new Value.Constant(e.test(Collections.<String, Object>emptyMap()))
            : new Value.Condition(slots++, e);
    }

    private Value number(String text) {
        Expression e = Expression.parse(text, names.known(-1), planner.dyn);
        return e.names().isEmpty() ? new Value.Constant(e.number(Collections.<String, Object>emptyMap()))
            : new Value.Num(slots++, e);
    }

    private Value text(String template, int parameter, Set<String> known) {
        Set<String> used = Expression.templateNames(template, known);
        if (used.isEmpty()) {
            return new Value.Constant(Value.cut(template, planner.textMax));
        }
        return new Value.Text(slots++, used, parameter >= 0 ? MethodNames.argName(parameter) : null,
            spy.format(Value.TEXT_FIELD, template), planner.textMax);
    }

    private Value raw(int parameter) {
        String field = parameter >= 0 ? MethodNames.argName(parameter) : "result";
        return new Value.Raw(slots++, Collections.singleton(field), field,
            spy.format(Value.TEXT_FIELD, "${" + field + "}"), planner.textMax);
    }

    // ---- definition --------------------------------------------------------------------------------------------

    private SpyDefinition build() {
        // the outcome matters to the Span only when there is an annotation that can change it
        boolean needsOutcome = span != null && (!failureRules.isEmpty() || !ignored.isEmpty());
        boolean timed = false;
        for (MetricOutput m : metrics) {
            needsOutcome |= m.needsOutcome();
            timed |= m.isTimed();
        }
        FailureRules failures = needsOutcome
            ? new FailureRules(failureRules.toArray(new FailureRules.Rule[0]), ignored) : null;

        List<Value> written = new ArrayList<Value>(); // as soon as they are known
        List<Value> kept = new ArrayList<Value>();    // read for the exit
        if (span != null) {
            written.add(span.operation);
            if (span.when != null) {
                written.add(span.when);
            }
        }
        for (MethodProbe.SpanAttr a : spanAttrs) {
            written.add(a.value);
        }
        for (MethodProbe.TraceAttr a : traceAttrs) {
            written.add(a.value);
        }
        if (failures != null) {
            for (FailureRules.Rule r : failureRules) {
                kept.add(r.when);
                if (r.type != null) {
                    kept.add(r.type);
                }
            }
        }

        for (MetricOutput m : metrics) {
            m.addValuesTo(kept);
        }

        boolean exit = failures != null || !metrics.isEmpty();
        boolean entry = span != null;
        Set<String> fields = new TreeSet<String>();
        for (Value v : written) {
            v.addFieldsTo(fields);
            entry |= !v.atExit();
            exit |= v.atExit();
        }
        List<Value> keptAtEntry = new ArrayList<Value>();
        for (Value v : kept) {
            v.addFieldsTo(fields);
            if (!v.atExit() && !v.constant()) {
                keptAtEntry.add(v);
            }
        }
        if (failures != null) {
            fields.add("error");
        }

        boolean usesTime = fields.contains("time");
        timed |= usesTime;
        List<SpyDefArg> onEnter = new ArrayList<SpyDefArg>();
        for (String field : fields) {
            Integer argument = names.argument(field);
            if (argument != null) {
                onEnter.add(spy.fetchArg(field, argument));
            }
        }
        entry |= timed || !onEnter.isEmpty();

        MethodProbe probe = new MethodProbe(planner.tracer, slots, entry, timed, usesTime, span,
            spanAttrs.toArray(new MethodProbe.SpanAttr[0]), traceAttrs.toArray(new MethodProbe.TraceAttr[0]), failures,
            metrics.toArray(new MetricOutput[0]), keptAtEntry.toArray(new Value[0]));
        SpyDefinition sdef = spy.instance(definitionName);
        if (entry) {
            onEnter.add((SpyProcessor) probe::enter);
            sdef = sdef.onEnter(onEnter.toArray(new SpyDefArg[0]));
        }
        if (exit) {
            SpyProcessor returned = probe::returned;
            SpyProcessor failed = probe::failed;
            sdef = fields.contains("result") ? sdef.onReturn(spy.fetchRetVal("result"), returned) : sdef.onReturn(returned);
            sdef = fields.contains("error") ? sdef.onError(spy.fetchError("error"), failed) : sdef.onError(failed);
        }
        return sdef;
    }
}
