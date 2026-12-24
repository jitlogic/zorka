package com.example.annotatedapp;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Target;
import com.jitlogic.zorka.annotations.Trace;

/** {@code @Trace}. */
public class Traces implements TracesInterface {

    private final String name = "me";

    @Trace("place-order")
    @Attr(value = "order.status", expr = "${result}")
    public static String place(@Attr(value = "order.id", expr = "${arg.id}", to = {Target.TRACE, Target.SPAN}) Order o) {
        return step(o);
    }

    @Trace("checkout")
    public static void checkout(Order o) {
        charge(o, "me");
    }

    public static String step(Order o) {
        return o.status;
    }

    @Trace(value = "charge ${arg1.status:none} by ${arg2~3}", type = "job")
    public static void charge(Order o, String who) {
    }

    @Trace(value = "large", when = "${arg1} >= 100")
    @Attr(value = "sum", expr = "${result}")
    public static int large(@Attr(value = "amount", to = {Target.TRACE, Target.SPAN}) int amount) {
        return amount + 1;
    }

    @Trace(value = "always", when = "")
    public static void changing(Order o) {
        o.status = "CHANGED";
    }

    @Trace(value = "slow", minDurationMs = 60000)
    public static void neverSlowEnough() {
    }

    @Trace(value = "quick", minDurationMs = 0)
    public static void anyDuration() {
    }

    @Trace(value = "sleeping", minDurationMs = 5)
    public static void sleeping(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    @Trace("boom")
    public static void boom() {
        throw new IllegalStateException("boom");
    }

    @Trace(value = "level ${arg1}")
    public static int nested(int level) {
        return level == 0 ? 0 : nested(level - 1);
    }

    /** The test has a Probe that begins a {@code job} Span here. */
    @Trace(value = "report", type = "db", minDurationMs = 60000)
    @Attr(value = "rows", expr = "${result}")
    public static int job(@Attr(value = "day", to = Target.SPAN) @Attr("month") int day) {
        return day * 2;
    }

    public static Object instance() {
        Traces t = new Traces();
        t.hidden();
        t.byDefault();
        return null;
    }

    @Trace("hidden ${self.name}")
    private void hidden() {
    }
}
