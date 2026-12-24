package com.example.annotatedapp;

import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Counter;
import com.jitlogic.zorka.annotations.Failure;
import com.jitlogic.zorka.annotations.Gauge;
import com.jitlogic.zorka.annotations.Label;
import com.jitlogic.zorka.annotations.Target;
import com.jitlogic.zorka.annotations.Timed;
import com.jitlogic.zorka.annotations.Trace;

/** Every kind of output reads the argument, the result and the exception, next to outputs that don't. */
public final class Hostiles {

    private Hostiles() {
    }

    @Trace(value = "op ${arg1} ${arg1.value}")
    @Attr(value = "result", to = {Target.TRACE, Target.METRICS})
    @Attr(value = "result.value", expr = "${result.value} ${result}")
    @Attr(value = "error.text", expr = "${error.message} ${error}")
    @Attr(value = "ok", expr = "${arg2}")
    @Timed(value = "hostile.when", when = "${arg1} == 'x' || ${result} == 'x' || ${arg1.value} > 1")
    @Timed(value = "hostile.label", labels = {@Label(value = "l", expr = "${arg1.value} ${arg1}"),
        @Label(value = "m", expr = "${result}")})
    @Counter(value = "hostile.add", add = "${arg1}")
    @Counter(value = "hostile.add.too", add = "${result.value} + ${arg1.value}")
    @Gauge("hostile.gauge")
    @Counter("hostile.ok")
    @Failure(when = "${result} == 'x' || ${arg1} == ${result}", type = "${result}")
    @Failure(when = "${result.value} == 'x'", type = "${arg1.value}")
    public static Object call(@Attr(value = "arg", to = {Target.TRACE, Target.METRICS}) @Attr(value = "arg.span",
        to = Target.SPAN) @Attr(value = "arg.value", expr = "${arg.value}", to = Target.SPAN) Object o, int ok) {
        if (o instanceof RuntimeException) {
            throw (RuntimeException) o;
        }
        return o;
    }

    @Trace(value = "never", when = "${arg1} == 'x' || ${arg1.value} == 'x'")
    @Attr(value = "ok", expr = "${arg2}")
    public static Object condition(Object o, int ok) {
        return o;
    }
}
