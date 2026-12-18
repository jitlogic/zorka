/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.mod.support;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.TaskHandle;
import com.jitlogic.zorka.core.mod.ModuleContextImpl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/**
 * Test Modules and catalogs. Modules record what happens to them in {@link #EVENTS}.
 */
public class TestModules {

    public static final List<String> EVENTS = Collections.synchronizedList(new ArrayList<String>());

    public static final String PROBE_PREFIX = "com.jitlogic.zorka.core.test.spy.probe";

    public static void event(String e) {
        EVENTS.add(e);
    }

    public static List<String> events() {
        synchronized (EVENTS) {
            return new ArrayList<String>(EVENTS);
        }
    }

    /** Records its creation and stop, and two stop actions. */
    public static class Base extends AgentModule {
        public Base(ModuleContext ctx) {
            super(ctx);
            event("create:" + ctx.moduleId());
            ctx.onStop(() -> event("onStop1:" + ctx.moduleId()));
            ctx.onStop(() -> event("onStop2:" + ctx.moduleId()));
        }

        @Override
        public void stop() {
            event("stop:" + id());
        }
    }

    public static class ModA extends Base {
        public final ModB b;

        public ModA(ModuleContext ctx) {
            super(ctx);
            b = ctx.require(ModB.class);
        }
    }

    public static class ModB extends Base {
        public ModB(ModuleContext ctx) {
            super(ctx);
        }
    }

    public static class ModC extends Base {
        public ModC(ModuleContext ctx) {
            super(ctx);
        }
    }

    public static class Cyc1 extends Base {
        public Cyc1(ModuleContext ctx) {
            super(ctx);
            ctx.require(Cyc2.class);
        }
    }

    public static class Cyc2 extends Base {
        public Cyc2(ModuleContext ctx) {
            super(ctx);
            ctx.require(Cyc1.class);
        }
    }

    /** Requires a Module that is not in any catalog. */
    public static class NeedsUnknown extends Base {
        public NeedsUnknown(ModuleContext ctx) {
            super(ctx);
            ctx.require(NotInCatalog.class);
        }
    }

    public static class NotInCatalog extends Base {
        public NotInCatalog(ModuleContext ctx) {
            super(ctx);
        }
    }

    /** Its stop() throws. */
    public static class BadStop extends Base {
        public BadStop(ModuleContext ctx) {
            super(ctx);
            ctx.onStop(() -> {
                throw new IllegalStateException("onStop fails");
            });
        }

        @Override
        public void stop() {
            event("stop:" + id());
            throw new IllegalStateException("stop fails");
        }
    }

    /** Schedules a task. */
    public static class Sched extends Base {
        public final TaskHandle task;

        public Sched(ModuleContext ctx) {
            super(ctx);
            task = ctx.schedule(() -> event("run:" + ctx.moduleId()), 1000, 0);
        }
    }

    /** Created by a Module Trigger. */
    public static class Trig extends Base {
        public Trig(ModuleContext ctx) {
            super(ctx);
        }
    }

    public static class Trig2 extends Base {
        public Trig2(ModuleContext ctx) {
            super(ctx);
        }
    }

    /** Simulates a class load (as the class transformer does) while it is being created. */
    public static class NestOuter extends Base {
        public NestOuter(ModuleContext ctx) {
            super(ctx);
            ((ModuleContextImpl) ctx).agentInstance().getModuleManager().probe("com.example.nest.inner.Cls");
            event("created-body:" + ctx.moduleId());
        }
    }

    /** Triggered during the creation of {@link NestOuter}, which it requires. */
    public static class NestInner extends Base {
        public final NestOuter outer;

        public NestInner(ModuleContext ctx) {
            super(ctx);
            outer = ctx.require(NestOuter.class);
        }
    }

    /** Triggered together with {@link NestInner}; requires nothing. */
    public static class NestFree extends Base {
        public NestFree(ModuleContext ctx) {
            super(ctx);
        }
    }

    public static final ModuleCatalog CATALOG = ModuleCatalog.of(
            entry("a", ModA.class.getName(), ctx -> new ModA(ctx)),
            entry("b", ModB.class.getName(), ctx -> new ModB(ctx)),
            entry("c", ModC.class.getName(), ctx -> new ModC(ctx)),
            entry("cyc1", Cyc1.class.getName(), ctx -> new Cyc1(ctx)),
            entry("cyc2", Cyc2.class.getName(), ctx -> new Cyc2(ctx)),
            entry("needs-unknown", NeedsUnknown.class.getName(), ctx -> new NeedsUnknown(ctx)),
            entry("fails/runtime", "com.example.Never", ctx -> {
                ctx.onStop(() -> event("onStop:fails/runtime"));
                throw new RuntimeException("constructor fails");
            }),
            entry("fails/ncdfe", "com.example.Never", ctx -> {
                ctx.onStop(() -> event("onStop:fails/ncdfe"));
                throw new NoClassDefFoundError("com/example/Missing");
            }),
            entry("mismatch", "com.example.Other", ctx -> new ModC(ctx)),
            entry("badstop", BadStop.class.getName(), ctx -> new BadStop(ctx)),
            entry("sched", Sched.class.getName(), ctx -> new Sched(ctx)),
            entry("trig", Trig.class.getName(), ctx -> new Trig(ctx), PROBE_PREFIX),
            entry("trig2", Trig2.class.getName(), ctx -> new Trig2(ctx)),
            entry("nest/outer", NestOuter.class.getName(), ctx -> new NestOuter(ctx), "com.example.nest.outer."),
            entry("nest/inner", NestInner.class.getName(), ctx -> new NestInner(ctx), "com.example.nest.inner."),
            entry("nest/free", NestFree.class.getName(), ctx -> new NestFree(ctx), "com.example.nest.inner.")
    );

    /** Second catalog: a duplicate of {@code b} and one new Module. */
    public static final ModuleCatalog CATALOG2 = ModuleCatalog.of(
            entry("b", ModC.class.getName(), ctx -> new ModC(ctx)),
            entry("d", ModC.class.getName(), ctx -> new ModC(ctx))
    );
}
