package com.example.annotatedapp;

import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Counter;
import com.jitlogic.zorka.annotations.Gauge;
import com.jitlogic.zorka.annotations.Label;
import com.jitlogic.zorka.annotations.Target;
import com.jitlogic.zorka.annotations.Timed;

/** Names that differ here but not in Prometheus, or that it does not allow. */
public final class PrometheusNames {

    private PrometheusNames() {
    }

    // ---- labels: the metric itself is good

    @Timed(value = "names.error", labels = @Label(value = "error_type", expr = "app"))
    public static void errorType() {
        throw new IllegalStateException("counted by type");
    }

    @Attr(value = "error-type", expr = "app", to = Target.METRICS)
    @Counter("names.error.attr")
    public static void errorTypeAttr() {
    }

    @Counter(value = "names.repeated", labels = {@Label(value = "order.id", expr = "1"), @Label(value = "order_id", expr = "2")})
    public static void repeated() {
    }

    @Attr(value = "order.id", expr = "attr", to = Target.METRICS)
    @Counter(value = "names.repeated.attr", labels = @Label(value = "order-id", expr = "label"))
    public static void repeatedAttr() {
    }

    @Timed(value = "names.bucket", labels = @Label(value = "le", expr = "x"))
    @Counter(value = "names.no.bucket", labels = @Label(value = "le", expr = "x"))
    public static void bucket() {
    }

    @Attr(value = "le", expr = "x", to = Target.METRICS)
    @Timed("names.bucket.attr")
    public static void bucketAttr() {
    }

    @Counter(value = "names.agent", labels = @Label(value = "local_service", expr = "x"))
    public static void agentAttribute() {
    }

    @Counter(value = "names.name", labels = @Label(value = "__name__", expr = "x"))
    public static void nameLabel() {
    }

    @Counter(value = "names.digit", labels = {@Label(value = "9ds", expr = "x"), @Label(value = "v2", expr = "y")})
    public static void digitLabel() {
    }

    // ---- metrics

    @Counter("3ds.checks")
    @Counter("checks.3ds")
    public static void digit() {
    }

    @Counter("names.same")
    @Counter("names_same")
    @Counter("names.same.total")
    @Counter("names.same.not")
    public static void same() {
    }

    /** The histogram has samples {@code _bucket}, {@code _count} and {@code _sum}. */
    @Timed("names.time")
    @Gauge(value = "names.time.seconds.bucket", sample = "5", unit = "{call}")
    @Gauge(value = "names.time.seconds.count", sample = "5", unit = "{call}")
    @Gauge(value = "names.time.seconds", sample = "5", unit = "{s}")
    @Gauge(value = "names.time.seconds.max", sample = "5", unit = "{s}")
    public static void histogram() {
    }
}
