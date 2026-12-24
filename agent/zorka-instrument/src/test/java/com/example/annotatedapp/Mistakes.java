package com.example.annotatedapp;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Counter;
import com.jitlogic.zorka.annotations.Failure;
import com.jitlogic.zorka.annotations.Gauge;
import com.jitlogic.zorka.annotations.Label;
import com.jitlogic.zorka.annotations.Target;
import com.jitlogic.zorka.annotations.Timed;
import com.jitlogic.zorka.annotations.Trace;

/** One mistake per method, next to an annotation without one: the attribute {@code ok}. */
public class Mistakes {

    private Mistakes() {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "bad", expr = "${ordr.status}")
    public static void unknownName(Order order) {
    }

    @Attr(value = "ok", expr = "yes")
    public static void unknownNameOnParameter(int i, @Attr(value = "bad", expr = "${arg.id} ${result}") Order order) {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "bad", expr = "${arg}")
    public static void argOnMethod(Order order) {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "bad", expr = "${self}")
    public static void selfOfStatic() {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "bad", expr = "${ order.id }")
    public static void spaces(Order order) {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "bad", expr = "${order.id")
    public static void unclosed(Order order) {
    }

    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.condition", when = "${order.id} = 'x'")
    public static void malformedCondition(Order order) {
    }

    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.number", add = "many")
    public static void malformedNumber(Order order) {
    }

    /** The one above has a mistake, so the name is still free. */
    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.number", unit = "By")
    public static void nameLeftFree() {
    }

    @Attr(value = "ok", expr = "yes")
    @Gauge("mistakes.gauge")
    public static void gaugeOfVoid(Order order) {
    }

    @Attr(value = "ok", expr = "yes")
    @Trace(value = "bad", type = "batch")
    public static void unknownTraceType() {
    }

    @Attr(value = "ok", expr = "yes")
    @Trace("placed ${result}")
    public static String resultInOperation() {
        return "x";
    }

    @Attr(value = "ok", expr = "yes")
    @Trace(value = "bad", when = "${error} != null")
    public static void errorInTraceCondition() {
    }

    @Attr(value = "ok", expr = "yes")
    @Trace(value = "bad", when = "${time} > 5")
    public static void timeInTraceCondition() {
    }

    @Attr(value = "ok", expr = "yes")
    @Failure(when = "true", type = "${nobody}")
    public static void malformedFailure() {
    }

    @Attr(value = "ok", expr = "yes")
    @Failure(when = "${result.status == 'REJECTED'")
    public static String malformedFailureCondition() {
        return "x";
    }

    @Attr(value = "ok", expr = "yes")
    @Attr("bad")
    public static void resultOfVoid() {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "bad", expr = "x", to = {Target.TRACE, Target.METRICS})
    public static void labelWithoutMetric() {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "", expr = "x")
    public static void emptyAttribute() {
    }

    @Attr(value = "ok", expr = "yes")
    @Timed("")
    public static void emptyMetric() {
    }

    // ---- labels: the metric itself is good

    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.reserved", labels = @Label(value = "error.type", expr = "x"))
    public static void reservedLabel() {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "error.type", expr = "x", to = {Target.TRACE, Target.METRICS})
    @Counter("mistakes.reserved.attr")
    public static void reservedAttr() {
    }

    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.repeated", labels = {@Label(value = "l", expr = "first"), @Label(value = "l", expr = "second")})
    public static void repeatedLabel() {
    }

    @Attr(value = "ok", expr = "yes")
    @Attr(value = "l", expr = "attr", to = Target.METRICS)
    @Counter(value = "mistakes.repeated.attr", labels = @Label(value = "l", expr = "label"))
    public static void labelRepeatsAttr() {
    }

    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.empty.label", labels = @Label(value = "", expr = "x"))
    public static void emptyLabel() {
    }

    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.label", labels = {@Label(value = "good", expr = "g"), @Label(value = "l", expr = "${x}")})
    public static void malformedLabel() {
    }

    /** Agrees with {@link #malformedLabel} about the names of the labels, so it is no mistake. */
    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.label", labels = {@Label(value = "good", expr = "g"), @Label(value = "l", expr = "l")})
    public static void sameMetricWithoutMistake() {
    }

    @Attr(value = "ok", expr = "yes")
    @Counter("mistakes.first")
    public static void declaredFirst() {
    }

    @Attr(value = "ok", expr = "yes")
    @Counter(value = "mistakes.first", unit = "{item}")
    public static void declaredDifferently() {
    }

    // ---- SPAN with @Trace

    @Trace("wrong")
    @Attr(value = "order.status", expr = "${result.status}", to = Target.SPAN)
    @Attr(value = "ok", expr = "yes")
    public static Order resultToSpanOfTrace(Order order) {
        return order;
    }

    @Trace("wrong.raw")
    @Attr(value = "raw", to = {Target.SPAN, Target.TRACE})
    @Attr(value = "ok", expr = "yes")
    public static String rawResultToSpanOfTrace() {
        return "x";
    }

    public static class Alone {

        @Attr(value = "bad", expr = "${nobody}")
        public static void wrong() {
        }
    }
}
