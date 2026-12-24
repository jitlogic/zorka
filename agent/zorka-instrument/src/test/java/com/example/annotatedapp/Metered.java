package com.example.annotatedapp;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Counter;
import com.jitlogic.zorka.annotations.Failure;
import com.jitlogic.zorka.annotations.Gauge;
import com.jitlogic.zorka.annotations.Label;
import com.jitlogic.zorka.annotations.Outcome;
import com.jitlogic.zorka.annotations.Target;
import com.jitlogic.zorka.annotations.Timed;

import java.io.IOException;

/** {@code @Timed}, {@code @Counter}, {@code @Gauge}, {@code @Label}. Some methods return or throw their argument. */
public class Metered implements MeteredInterface {

    private static Object result(Object o) throws Exception {
        if (o instanceof Exception) {
            throw (Exception) o;
        }
        return o;
    }

    @Timed("app.work.duration")
    public static Object timed(Object o) throws Exception {
        return result(o);
    }

    @Timed("app.sleep")
    public static void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    @Timed(value = "app.any", on = Outcome.ANY)
    @Timed(value = "app.good", on = Outcome.SUCCESS)
    @Timed(value = "app.bad", on = Outcome.ERROR)
    @Counter("app.any.count")
    @Counter(value = "app.good.count", on = Outcome.SUCCESS)
    @Counter(value = "app.bad.count", on = Outcome.ERROR)
    @Gauge(value = "app.good.gauge", sample = "1", on = Outcome.SUCCESS)
    @Gauge(value = "app.bad.gauge", sample = "1", on = Outcome.ERROR)
    @Failure(when = "${result} == 'REJECTED'", type = "rejected")
    @Failure(ignore = IOException.class)
    public static Object outcomes(Object o) throws Exception {
        return result(o);
    }

    @Counter(value = "app.added", add = "${arg1}")
    public static void add(Number n) {
    }

    @Counter(value = "app.items", add = "${arg1.items.size()}", unit = "{item}")
    @Counter(value = "app.bytes", add = "${arg1.items.size()} * 100", unit = "By")
    public static void items(Order o) {
    }

    @Gauge("app.level")
    @Gauge(value = "app.level.twice", sample = "${result} * 2", unit = "{thing}", when = "${result} < 100")
    public static Object gauge(Object o) throws Exception {
        return result(o);
    }

    @Counter(value = "app.entry", when = "${arg1.status} == 'NEW'", add = "${arg1.status.length()}",
        labels = @Label(value = "status", expr = "${arg1.status}"))
    @Counter(value = "app.exit", when = "${result} == 'CHANGED'",
        labels = @Label(value = "status", expr = "${arg1.status} ${result}"))
    @Timed(value = "app.timed.long", when = "${time} > 10000")
    @Timed(value = "app.timed.short", when = "${time} >= 0")
    public static String change(Order o) {
        o.status = "CHANGED";
        return o.status;
    }

    @Timed(value = "app.labelled", family = "labelled", labels = {
        @Label(value = "zone", expr = "z"), @Label(value = "answer", expr = "${result}"),
        @Label(value = "problem", expr = "${error.message}"),
        @Label(value = "kind", expr = "${arg1}", allow = {"a", "b"})})
    @Counter("app.labelled.count")
    @Attr(value = "answer.length", expr = "${result.length()}", to = Target.METRICS)
    public static Object labelled(@Attr(value = "number", to = {Target.TRACE, Target.METRICS}) int number, Object o)
        throws Exception {
        return result(o);
    }

    @Counter(value = "app.kinds", labels = @Label(value = "kind", expr = "${arg1}", allow = {"a", "b"}))
    @Counter("app.kinds.too")
    public static void kinds(@Attr(value = "kind.attr", to = {Target.METRICS, Target.TRACE}, allow = "a") String kind) {
    }

    @Counter(value = "app.values", labels = @Label(value = "v", expr = "${arg1}"))
    public static void values(String v) {
    }

    @Counter(value = "app.mixed", labels = @Label(value = "v", expr = "${arg1}", allow = {"a", "b", "c"}))
    public static void mixedAllowed(String v) {
    }

    @Counter(value = "app.mixed", labels = @Label(value = "v", expr = "${arg1}"))
    public static void mixedLimited(String v) {
    }

    @Counter(value = "app.family.count", family = "counted")
    @Gauge(value = "app.family.gauge", family = "gauged", sample = "7",
        labels = @Label(value = "l", expr = "${arg1}"))
    public static void families(String l) {
    }

    @Timed("app.typed")
    @Failure(when = "${result} != 'OK'", type = "${result}")
    public static Object typed(Object o) throws Exception {
        return result(o);
    }

    @Counter(value = "app.shared", labels = {@Label(value = "b", expr = "1"), @Label(value = "a", expr = "2")})
    public static void sharedOne() {
    }

    @Counter(value = "app.shared", labels = {@Label(value = "a", expr = "2"), @Label(value = "b", expr = "1")})
    public static void sharedTwo() {
    }

    @Counter("app.calls")
    @Timed("app.fact")
    public static int recursive(int n) {
        return n == 0 ? 1 : n * recursive(n - 1);
    }

    @Counter("app.traced.too")
    public static void onlyCounted() {
    }

    public static Object instance() {
        Metered m = new Metered();
        m.hidden(1);
        m.byDefault();
        return m.overload(1) + m.overload("s");
    }

    private final String name = "me";

    @Counter(value = "app.hidden", labels = @Label(value = "who", expr = "${self.name}"))
    private void hidden(int i) {
    }

    @Counter("app.overload.int")
    private String overload(int i) {
        return "i";
    }

    @Counter("app.overload.text")
    private String overload(String s) {
        return "s";
    }
}
