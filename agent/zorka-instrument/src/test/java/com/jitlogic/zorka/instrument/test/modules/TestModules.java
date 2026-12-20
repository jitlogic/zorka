package com.jitlogic.zorka.instrument.test.modules;

import com.jitlogic.zorka.api.ModuleCatalog;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/** Catalogs of the test Modules: all of them, and one entry each (so a load check reports one Module). */
public final class TestModules {

    private TestModules() {
    }

    public static ModuleCatalog catalog() {
        return ModuleCatalog.of(
            entry("test/failing", "com.jitlogic.zorka.instrument.test.modules.FailingTestModule",
                ctx -> new FailingTestModule(ctx)),
            entry("test/faulty", "com.jitlogic.zorka.instrument.test.modules.FaultyTestModule",
                ctx -> new FaultyTestModule(ctx)),
            entry("test/forname", "com.jitlogic.zorka.instrument.test.modules.ForNameTestModule",
                ctx -> new ForNameTestModule(ctx)),
            entry("test/good", "com.jitlogic.zorka.instrument.test.modules.GoodTestModule",
                ctx -> new GoodTestModule(ctx)),
            entry("test/literal", "com.jitlogic.zorka.instrument.test.modules.ClassLiteralTestModule",
                ctx -> new ClassLiteralTestModule(ctx)));
    }

    /** Modules declaring Probe Groups; a separate catalog, so that the catalog-wide runs of {@link #catalog()} stay. */
    public static ModuleCatalog groups() {
        return GroupTestModules.catalog();
    }

    /** Modules declaring metrics; a separate catalog, like {@link #groups()}. */
    public static ModuleCatalog metrics() {
        return MetricTestModules.catalog();
    }

    /** Fixture Module {@code test/http-ext} of the HTTP span model tests (requires {@code http} of the builtins). */
    public static ModuleCatalog http() {
        return HttpExtTestModule.catalog();
    }

    /** The Module declaring the shared DB metrics; a separate catalog, like {@link #groups()}. */
    public static ModuleCatalog db() {
        return DbTestModules.catalog();
    }

    /** The Module declaring the shared messaging metrics; a separate catalog, like {@link #groups()}. */
    public static ModuleCatalog messaging() {
        return MessagingTestModules.catalog();
    }

    /** Modules declaring state gauges; a separate catalog, like {@link #groups()}. */
    public static ModuleCatalog state() {
        return StateTestModules.catalog();
    }

    public static ModuleCatalog good() {
        return only("test/good");
    }

    public static ModuleCatalog failing() {
        return only("test/failing");
    }

    public static ModuleCatalog faulty() {
        return only("test/faulty");
    }

    public static ModuleCatalog forname() {
        return only("test/forname");
    }

    public static ModuleCatalog literal() {
        return only("test/literal");
    }

    private static ModuleCatalog only(String id) {
        for (ModuleCatalog.Entry e : catalog().entries()) {
            if (e.id().equals(id)) {
                return ModuleCatalog.of(e);
            }
        }
        throw new IllegalArgumentException(id);
    }
}
