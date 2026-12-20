package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.db.DbMetrics;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/**
 * Test Module {@code test/db} declaring the shared DB metrics ({@link DbMetrics}) through two Probe Groups and the
 * Module-level metrics; not in {@link TestModules#catalog()}. Group {@link #GROUP_A} declares the pool gauges of
 * {@link PoolA} (every gauge), group {@link #GROUP_B} those of {@link PoolB} (other getter paths, no idle bounds).
 */
public final class DbTestModules {

    private static final String PKG = "com.jitlogic.zorka.instrument.test.modules.DbTestModules$";

    public static final String GROUP_A = "fixture.db.a";
    public static final String GROUP_B = "fixture.db.b";

    private DbTestModules() {
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(entry("test/db", PKG + "Db", ctx -> new Db(ctx)));
    }

    /** A pool with flat getters: used 3, idle 5, max 10, pending 2, idle max 8, idle min 1. */
    public static class PoolA {
        public int getActive() {
            return 3;
        }

        public int getIdle() {
            return 5;
        }

        public int getMax() {
            return 10;
        }

        public int getPending() {
            return 2;
        }

        public int getIdleMax() {
            return 8;
        }

        public int getIdleMin() {
            return 1;
        }
    }

    /** A pool with nested getters: {@code stats.busy}, {@code stats.free}, {@code config.maxSize}, {@code stats.waiting}. */
    public static class PoolB {
        public static class Stats {
            public int getBusy() {
                return 3;
            }

            public int getFree() {
                return 5;
            }

            public int getWaiting() {
                return 2;
            }
        }

        public static class Config {
            public int maxSize = 10;
        }

        public final Config config = new Config();

        public Stats getStats() {
            return new Stats();
        }
    }

    /** Declares every {@link DbMetrics} metric: operations on both groups and the Module, the rest twice. */
    public static class Db extends AgentModule {
        public final Spy spy;
        public final ProbeGroup groupA, groupB;
        public final DbMetrics.Operations opsA, opsB, opsModule;
        public final DbMetrics.Rows rowsA, rowsB;
        public final DbMetrics.PoolGauges poolsA, poolsB;
        public final CounterMetric timeoutsA, timeoutsB;
        public final CallMetric waitA, waitB;

        public Db(ModuleContext ctx) {
            super(ctx);
            spy = ctx.spy();
            groupA = ctx.group(GROUP_A);
            groupB = ctx.group(GROUP_B);
            opsA = DbMetrics.operations(groupA.metrics());
            opsB = DbMetrics.operations(groupB.metrics());
            opsModule = DbMetrics.operations(ctx.metrics());
            rowsA = DbMetrics.rows(groupA.metrics());
            rowsB = DbMetrics.rows(groupB.metrics());
            poolsA = DbMetrics.poolGauges(groupA.metrics()).used("active").idle("idle").max("max")
                .pending("pending").idleMax("idleMax").idleMin("idleMin");
            poolsB = DbMetrics.poolGauges(groupB.metrics()).used("stats", "busy").idle("stats", "free")
                .max("config", "maxSize").pending("stats", "waiting");
            timeoutsA = DbMetrics.poolTimeouts(groupA.metrics());
            timeoutsB = DbMetrics.poolTimeouts(groupB.metrics());
            waitA = DbMetrics.poolWaitTime(groupA.metrics());
            waitB = DbMetrics.poolWaitTime(ctx.metrics());
        }
    }
}
