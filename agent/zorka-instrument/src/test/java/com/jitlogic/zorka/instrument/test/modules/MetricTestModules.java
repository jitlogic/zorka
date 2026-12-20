package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.ZabbixKey;

import java.util.concurrent.atomic.AtomicInteger;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/**
 * Test Modules that declare metrics ({@link TestModules#metrics()}; not in {@link TestModules#catalog()}, which
 * catalog-wide runs use, and their names are not catalogued). {@code test/metrics} declares through the Probe
 * Group {@code fixture.metrics}; the others through {@code ctx.metrics()}, to share, clash with, or take the
 * family of its call metric.
 */
public final class MetricTestModules {

    private static final String PKG = "com.jitlogic.zorka.instrument.test.modules.MetricTestModules$";

    public static final String CALL = "fixture.request.duration";
    public static final String FAMILY = "fixture.calls";
    public static final double LEVEL = 7.0;
    /** MBean of the legacy {@code zorkaStats} statistic {@code FX_CALLS} also feeds (scanned as {@code zorka_stats}). */
    public static final String STATS_BEAN = "zorka:type=ZorkaStats,name=FixtureStats";

    private MetricTestModules() {
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            entry("test/metrics", PKG + "Declaring", ctx -> new Declaring(ctx)),
            entry("test/metrics-same", PKG + "Same", ctx -> new Same(ctx)),
            entry("test/metrics-mismatch", PKG + "Mismatch", ctx -> new Mismatch(ctx)),
            entry("test/metrics-family", PKG + "Family", ctx -> new Family(ctx)),
            entry("test/metrics-collide", PKG + "Collide", ctx -> new Collide(ctx)));
    }

    /** Id of the Extension {@link #extCatalog()} is attached as. */
    public static final String EXT = "fixext";
    /** Family of {@link ExtCalls}: lacks the {@code fixext.} prefix. */
    public static final String EXT_FAMILY = "fixture.ext.calls";
    /** Family of {@link ExtCollide}: its {@code .calls} key is the built-in key of {@link Collide}. */
    public static final String COLLIDE_FAMILY = "fixext.collide";

    /** Catalog of the Extension {@link #EXT} (attach it with {@code InstrumentFixture.Builder.extension}). */
    public static ModuleCatalog extCatalog() {
        return ModuleCatalog.of(
            entry(EXT + "/calls", PKG + "ExtCalls", ctx -> new ExtCalls(ctx)),
            entry(EXT + "/collide", PKG + "ExtCollide", ctx -> new ExtCollide(ctx)));
    }

    /** Extension Module: call metric {@code fixture.ext.duration} with the family {@link #EXT_FAMILY} (no prefix). */
    public static class ExtCalls extends AgentModule {
        public final CallMetric calls;

        public ExtCalls(ModuleContext ctx) {
            super(ctx);
            calls = ctx.metrics().call("fixture.ext.duration", "s", EXT_FAMILY, "http.route");
        }
    }

    /** Extension Module: call metric with the family {@link #COLLIDE_FAMILY}. */
    public static class ExtCollide extends AgentModule {
        public final CallMetric calls;

        public ExtCollide(ModuleContext ctx) {
            super(ctx);
            calls = ctx.metrics().call("fixext.collide.duration", "s", COLLIDE_FAMILY, "http.route");
        }
    }

    /** Built-in Module with the key {@code fixext.collide.calls}, which {@link ExtCollide}'s family would take. */
    public static class Collide extends AgentModule {
        public Collide(ModuleContext ctx) {
            super(ctx);
        }

        @ZabbixKey(COLLIDE_FAMILY + ".calls")
        public String calls() {
            return "builtin";
        }
    }

    private static SpyDefinition def(Spy spy, String name) {
        return spy.instrument(name).include(spy.byMethod("com.example.fakeapp.FakeAppClass", "run"));
    }

    /**
     * Group {@code fixture.metrics}: call metric {@link #CALL} (family {@link #FAMILY}, labels route and method), a
     * counter and a gauge with their own families. {@code FX_CALLS} has {@code callEnter}, {@code callStats} and a
     * legacy {@code zorkaStats} statistic ({@link #STATS_BEAN}), {@code FX_COUNT} has {@code count}.
     */
    public static class Declaring extends AgentModule {
        public final ProbeGroup group;
        public final CallMetric calls;
        public final CounterMetric hits;
        public final GaugeMetric level;
        /** Runs of the {@code onCollect} observer, which sets the gauge to {@link #LEVEL}. */
        public final AtomicInteger observed = new AtomicInteger();

        public Declaring(ModuleContext ctx) {
            super(ctx);
            group = ctx.group("fixture.metrics");
            Metrics metrics = group.metrics();
            calls = metrics.call(CALL, "s", FAMILY, "http.route", "http.request.method");
            hits = metrics.counter("fixture.request.count", "1", "fixture.hits", "http.route");
            level = metrics.gauge("fixture.queue.depth", "{item}", "fixture.level");
            metrics.onCollect(() -> {
                observed.incrementAndGet();
                level.set(LEVEL);
            });
            Spy spy = ctx.spy();
            group.add(def(spy, "FX_CALLS")
                .onEnter(spy.callEnter(calls))
                .onSubmit(spy.callStats(calls, "T", "ROUTE", "METHOD"),
                    spy.zorkaStats("java", STATS_BEAN, "stats", "ALL", "T", null, Spy.ACTION_STATS)));
            group.add(def(spy, "FX_COUNT")
                .onSubmit(spy.count(hits, "ROUTE")));
        }
    }

    /** Declares {@link #CALL} exactly as {@link Declaring} does, through {@code ctx.metrics()}. */
    public static class Same extends AgentModule {
        public final CallMetric calls;

        public Same(ModuleContext ctx) {
            super(ctx);
            calls = ctx.metrics().call(CALL, "s", FAMILY, "http.route", "http.request.method");
        }
    }

    /** Declares {@link #CALL} with another unit. */
    public static class Mismatch extends AgentModule {
        public final CallMetric calls;

        public Mismatch(ModuleContext ctx) {
            super(ctx);
            calls = ctx.metrics().call(CALL, "ms", FAMILY, "http.route", "http.request.method");
        }
    }

    /** Declares another call metric with the family {@link #FAMILY}. */
    public static class Family extends AgentModule {
        public final CallMetric calls;

        public Family(ModuleContext ctx) {
            super(ctx);
            calls = ctx.metrics().call("fixture.other.duration", "s", FAMILY, "http.route");
        }
    }
}
