package com.example.annotatedapp;

import com.jitlogic.zorka.annotations.Failure;
import com.jitlogic.zorka.annotations.Trace;

import java.io.FileNotFoundException;
import java.io.IOException;

/** {@code @Failure} on Spans; the argument is the result, or thrown. */
public final class Failures {

    private Failures() {
    }

    private static String result(Object o) throws Exception {
        if (o instanceof Exception) {
            throw (Exception) o;
        }
        return (String) o;
    }

    @Trace("typed")
    @Failure(when = "${result} == 'REJECTED'", type = "rejected")
    @Failure(when = "${result} == 'LATE'", type = "late ${arg1}")
    @Failure(when = "${result} != 'OK'")
    public static String typed(Object o) throws Exception {
        return result(o);
    }

    @Trace("ignoring")
    @Failure(ignore = {IOException.class, IllegalStateException.class})
    public static String ignoring(Object o) throws Exception {
        return result(o);
    }

    @Trace(value = "sometimes", when = "${arg2}")
    @Failure(when = "${result} == 'REJECTED'", type = "rejected", ignore = FileNotFoundException.class)
    public static String sometimes(Object o, boolean trace) throws Exception {
        return result(o);
    }

    @Failure(when = "${result} == 'REJECTED'", type = "rejected")
    public static String untraced(Object o) throws Exception {
        return result(o);
    }

    @Failure(ignore = IOException.class)
    public static String onlyIgnoring(Object o) throws Exception {
        return result(o);
    }

    @Trace(value = "short", minDurationMs = 60000)
    @Failure(when = "true", type = "always")
    public static String shortCall(Object o) throws Exception {
        return result(o);
    }

    @Trace("changed")
    @Failure(when = "${arg1.length} == 0", type = "${arg1.length}")
    public static void changed(StringBuilder sb) {
        sb.append("x");
    }

    /** The test has a Probe that begins a {@code job} Span here. */
    @Failure(when = "${result} == 'REJECTED'", type = "rejected")
    public static String job(Object o) throws Exception {
        return result(o);
    }

    /** The test has a Probe that begins a {@code job} Span here. */
    @Trace("job")
    @Failure(when = "${result} == 'REJECTED'", type = "rejected")
    @Failure(ignore = IOException.class)
    public static String tracedJob(Object o) throws Exception {
        return result(o);
    }
}
