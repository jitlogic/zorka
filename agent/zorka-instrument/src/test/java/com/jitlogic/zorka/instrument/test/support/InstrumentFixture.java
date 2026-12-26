package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.spy.SpyClassLookup;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.instrument.BuiltinModules;

import javax.management.MBeanServer;
import javax.management.MalformedObjectNameException;
import javax.management.ObjectName;
import java.io.File;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * A fresh agent with given Module Catalogs, for tests of Modules. Uses no JUnit or other test-framework class: it
 * runs inside the recording class loader of the class loading safety tests.
 *
 * <pre>
 * try (InstrumentFixture f = InstrumentFixture.builder().modules("jdbc").tracer(true).start()) {
 *     f.sdefs() ...
 * }
 * </pre>
 *
 * <p>Without {@link Builder#modules(String...)} the key {@code modules} is empty: the agent creates no Module
 * (not even the default {@code init}). {@link Builder#unset(String...)} resets keys to their defaults, for tests of
 * the defaults.</p>
 */
public final class InstrumentFixture implements AutoCloseable {

    /** Collects what the fixture starts with. */
    public static final class Builder {

        private final List<ModuleCatalog> catalogs = new ArrayList<ModuleCatalog>();
        private final Properties extra = new Properties();
        private boolean tracer;
        private boolean dtrace;
        private Instrumentation instrumentation;
        private String modules = "";
        private final List<String> unset = new ArrayList<String>();
        private final Map<String, ModuleCatalog> extensions = new LinkedHashMap<String, ModuleCatalog>();
        private final Set<String> expected = new HashSet<String>();
        private final List<String> ownPaths = new ArrayList<String>();
        private final List<String> tracerExclusions = new ArrayList<String>();

        private Builder() {
        }

        /** Catalogs the agent gets, in order; {@code BuiltinModules.catalog()} when never called. */
        public Builder catalog(ModuleCatalog... catalogs) {
            this.catalogs.addAll(Arrays.asList(catalogs));
            return this;
        }

        /**
         * Attaches a catalog as Extension {@code id} before the agent starts (as {@code ExtensionTestKit} does): its
         * Module ids start with {@code id + "/"} and are listed in {@code modules} like any other.
         */
        public Builder extension(String id, ModuleCatalog catalog) {
            extensions.put(id, catalog);
            return this;
        }

        /** Sets {@code tracer} (default off). */
        public Builder tracer(boolean on) {
            this.tracer = on;
            return this;
        }

        /** Sets {@code tracer.distributed} (default off). */
        public Builder dtrace(boolean on) {
            this.dtrace = on;
            return this;
        }

        /** Gives the agent a real retransformer on this; without, one that does nothing. */
        public Builder instrumentation(Instrumentation instrumentation) {
            this.instrumentation = instrumentation;
            return this;
        }

        /** Outputs that the application's side of an Embedded Agent expects ({@code metrics}, {@code spans}, {@code traces}). */
        public Builder expected(String... outputs) {
            expected.addAll(Arrays.asList(outputs));
            return this;
        }

        /** Patterns of the application's own pages, as an Embedded Agent gets them. */
        public Builder ownPaths(String... patterns) {
            ownPaths.addAll(Arrays.asList(patterns));
            return this;
        }

        /** Fixed exclusions of the tracer, as an Embedded Agent sets them. */
        public Builder tracerExclusions(String... matchers) {
            tracerExclusions.addAll(Arrays.asList(matchers));
            return this;
        }

        /** Any config property; applied last, so it overrides the base and the builder's own keys. */
        public Builder prop(String key, String value) {
            extra.setProperty(key, value);
            return this;
        }

        /** Sets {@code modules} to the ids joined with commas. */
        public Builder modules(String... ids) {
            StringBuilder sb = new StringBuilder();
            for (String id : ids) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(id);
            }
            this.modules = sb.toString();
            return this;
        }

        /**
         * Resets keys to the agent's defaults (core {@code zorka.properties}; removed when it has none), as for a
         * configuration that does not set them. Applied after everything else.
         */
        public Builder unset(String... keys) {
            unset.addAll(Arrays.asList(keys));
            return this;
        }

        /** Creates the agent and starts it. */
        public InstrumentFixture start() {
            List<ModuleCatalog> cs = new ArrayList<ModuleCatalog>(catalogs);
            if (cs.isEmpty()) {
                cs.add(BuiltinModules.catalog());
            }
            File home;
            try {
                home = Files.createTempDirectory("zorka-instrument").toFile();
            } catch (IOException e) {
                throw new IllegalStateException("Cannot create temp home dir", e);
            }
            Properties props = baseProperties(home);
            props.setProperty("tracer", tracer ? "yes" : "no");
            props.setProperty("tracer.distributed", dtrace ? "yes" : "no");
            props.setProperty("modules", modules);
            for (String k : extra.stringPropertyNames()) {
                props.setProperty(k, extra.getProperty(k));
            }
            Properties defaults = ZorkaConfig.defaultProperties(AgentConfig.DEFAULT_CONF_PATH);
            for (String k : unset) {
                if (defaults.containsKey(k)) {
                    props.setProperty(k, defaults.getProperty(k));
                } else {
                    props.remove(k);
                }
            }
            return new InstrumentFixture(home, props, this::setEmbedded, cs, extensions, instrumentation);
        }

        private void setEmbedded(AgentConfig config) {
            if (!expected.isEmpty() || !ownPaths.isEmpty() || !tracerExclusions.isEmpty()) {
                config.setEmbedded(expected, ownPaths, tracerExclusions);
            }
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Same as {@code ZorkaFixture}, plus what keeps a Module test self-contained (no ports, no files). */
    private static Properties baseProperties(File home) {
        Properties p = ZorkaConfig.defaultProperties(AgentConfig.DEFAULT_CONF_PATH);
        p.setProperty("zorka.home.dir", home.getPath());
        p.setProperty("zorka.hostname", "test");
        p.setProperty("zorka.log.file", "no");
        p.setProperty("zorka.mbs.autoregister", "yes");
        p.setProperty("spy", "yes");
        p.setProperty("zabbix", "no");
        p.setProperty("zabbix.active", "no");
        p.setProperty("modules.auto", "no");
        p.setProperty("tracer.net", "no");
        p.setProperty("tracer.file", "no");
        return p;
    }

    private final File home;
    private final AgentInstance agent;
    private final long configErrorsBefore;
    private final long spyErrorsBefore;
    private final Set<ObjectName> zorkaMBeansBefore;
    private boolean closed;
    private Map<String, Object> traceAttrs = Collections.emptyMap();
    private String traceType;

    private InstrumentFixture(File home, Properties props, Consumer<AgentConfig> setup, List<ModuleCatalog> catalogs,
                              Map<String, ModuleCatalog> extensions, Instrumentation instrumentation) {
        this.home = home;
        SpyClassLookup.INSTANCE = new SpyClassLookup();
        this.configErrorsBefore = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        this.spyErrorsBefore = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        this.zorkaMBeansBefore = platformZorkaMBeans();
        AgentConfig config = new AgentConfig(props);
        setup.accept(config);
        this.agent = new AgentInstance(config, instrumentation != null
            ? new RealSpyRetransformer(instrumentation, config) : new TestSpyRetransformer(), catalogs);
        try {
            for (Map.Entry<String, ModuleCatalog> e : extensions.entrySet()) {
                agent.getExtensionManager().attach(e.getKey(), "classpath", e.getValue());
            }
            agent.start();
        } catch (RuntimeException | Error e) {
            try {
                close();
            } catch (RuntimeException | Error e2) {
                e.addSuppressed(e2);
            }
            throw e;
        }
    }

    /** @return the agent instance, for what the fixture does not wrap */
    public AgentInstance agent() {
        return agent;
    }

    /** @return the spy definitions of the agent, by name */
    public SortedMap<String, SpyDefinition> sdefs() {
        SortedMap<String, SpyDefinition> ret = new TreeMap<String, SpyDefinition>();
        for (SpyDefinition sdef : agent.getClassTransformer().getSdefs()) {
            ret.put(sdef.getName(), sdef);
        }
        return ret;
    }

    /** @return tracer include and exclude matchers, in matcher set order */
    public List<SpyMatcher> tracerMatchers() {
        return new ArrayList<SpyMatcher>(agent.getTracer().getMatcherSet().getMatchers());
    }

    /**
     * @return ids of the created Modules, in creation order (a required Module before its requirer)
     * @throws IllegalStateException after {@link #close()}
     */
    public List<String> createdModules() {
        ModuleRegistry registry = registry();
        return registry != null ? registry.ids() : Collections.<String>emptyList();
    }

    /**
     * @return slots of the created Modules, in creation order (their context, declared Probe Groups)
     * @throws IllegalStateException after {@link #close()}
     */
    public List<ModuleSlot> slots() {
        ModuleRegistry registry = registry();
        return registry != null ? registry.slots() : Collections.<ModuleSlot>emptyList();
    }

    /**
     * @return the created Module of a class; null when there is none
     * @throws IllegalStateException after {@link #close()}
     */
    public <T extends AgentModule> T module(Class<T> moduleClass) {
        ModuleRegistry registry = registry();
        return registry != null ? registry.get(moduleClass) : null;
    }

    /**
     * Runs the processor chains of a spy definition, as the agent does when an instrumented method runs: the given
     * stages in order, each until a processor returns null, inside one synthetic local trace that is not begun in
     * advance (the chain's own {@code tracer.begin} sets the marker). Sets {@code .CTX} when absent and adds each
     * stage to {@code .STAGES}. Needs the local tracer.
     *
     * @param sdef   name of a registered spy definition
     * @param rec    the record as the probes would have filled it; processors change it
     * @param stages stages to run ({@code SpyLib.ON_*})
     * @return the record after the last stage, or null when a chain dropped it
     * @throws IllegalArgumentException when there is no such definition
     */
    public Map<String, Object> run(String sdef, Map<String, Object> rec, int... stages) {
        SpyDefinition def = sdefs().get(sdef);
        if (def == null) {
            throw new IllegalArgumentException("No spy definition " + sdef + " in " + sdefs().keySet());
        }
        SymbolRegistry symbols = agent.getSymbolRegistry();
        LTraceHandler h = ((LTracer) agent.getTracer()).getLtHandler();
        Map<String, Object> attrs = new LinkedHashMap<String, Object>();
        Map<String, Object> r = rec;
        if (!r.containsKey(".CTX")) {
            r.put(".CTX", new SpyContext(def, "fake.Class", "method", "()V", 1));
        }
        h.traceEnter(symbols.methodId(InstrumentFixture.class.getName(), "run", "()V"), System.nanoTime());
        try {
            for (int stage : stages) {
                Object st = r.get(".STAGES");
                r.put(".STAGES", (st instanceof Integer ? (Integer) st : 0) | (1 << stage));
                for (com.jitlogic.zorka.api.SpyProcessor p : def.getProcessors(stage)) {
                    r = p.process(r);
                    if (r == null) {
                        break;
                    }
                }
                if (r == null) {
                    break;
                }
            }
            traceType = h.realTop().getMarker() != null
                ? symbols.symbolName(h.realTop().getMarker().getTraceId()) : null;
            Map<Integer, Object> top = h.realTop().getAttrs();
            if (top != null) {
                for (Map.Entry<Integer, Object> e : top.entrySet()) {
                    attrs.put(symbols.symbolName(e.getKey()), e.getValue());
                }
            }
        } finally {
            h.traceReturn(System.nanoTime());
        }
        traceAttrs = Collections.unmodifiableMap(attrs);
        return r;
    }

    /** @return Trace Type (name of the begun trace) of the last {@link #run}; null when it begun none */
    public String traceType() {
        return traceType;
    }

    /** @return attributes (by name) of the trace of the last {@link #run}; empty before any run */
    public Map<String, Object> traceAttrs() {
        return traceAttrs;
    }

    /**
     * Answers a Zabbix request with the agent's key dispatcher, e.g. {@code http.calls["stats","ALL"]}.
     *
     * @return the key's result
     * @throws IllegalStateException on an error or when there is no answer in 5 s
     */
    public Object zabbix(String query) {
        final Object[] ret = new Object[2];
        final CountDownLatch done = new CountDownLatch(1);
        agent.getZabbixKeyDispatcher().dispatch(query, new ZorkaCallback() {
            @Override
            public void handleResult(Object rslt) {
                ret[0] = rslt;
                done.countDown();
            }

            @Override
            public void handleError(Throwable e) {
                ret[1] = e;
                done.countDown();
            }
        });
        try {
            if (!done.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("no answer to " + query);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for " + query, e);
        }
        if (ret[1] != null) {
            throw new IllegalStateException(query + ": " + ret[1], (Throwable) ret[1]);
        }
        return ret[0];
    }

    public SymbolRegistry symbols() {
        return agent.getSymbolRegistry();
    }

    /** @return {@code CONFIG_ERRORS} counted since the fixture started */
    public long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - configErrorsBefore;
    }

    /**
     * @return {@code SPY_ERRORS} counted since the fixture started: errors that escaped the dispatch. It does not
     * count what a Module's processor throws; use {@link ProcessorFaults} to show that no processor threw
     */
    public long spyErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS) - spyErrorsBefore;
    }

    /** Stops the agent (the Module Registry stops Modules in reverse creation order) and deletes the temp home. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            agent.shutdown();
        } finally {
            unregisterNewZorkaMBeans();
            try {
                ZorkaUtil.rmrf(home);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot delete " + home, e);
            }
        }
    }

    private static final String ZORKA_MBEANS = "zorka:*";

    private static Set<ObjectName> platformZorkaMBeans() {
        try {
            return ManagementFactory.getPlatformMBeanServer().queryNames(new ObjectName(ZORKA_MBEANS), null);
        } catch (MalformedObjectNameException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Unregisters the {@code zorka:*} MBeans this agent left in the platform MBean server (registered as {@code java},
     * e.g. Zorka stats). The agent does not unregister them on shutdown; a later fixture in another class loader (the
     * class loading safety tests) would find them and fail to cast their value.
     */
    private void unregisterNewZorkaMBeans() {
        MBeanServer mbs = ManagementFactory.getPlatformMBeanServer();
        for (ObjectName on : platformZorkaMBeans()) {
            if (!zorkaMBeansBefore.contains(on)) {
                try {
                    mbs.unregisterMBean(on);
                } catch (Exception e) {
                    // already gone
                }
            }
        }
    }

    /** @return the temp home directory; deleted by {@link #close()} */
    public File home() {
        return home;
    }

    private ModuleRegistry registry() {
        if (closed) {
            throw new IllegalStateException("Fixture is closed");
        }
        return agent.getModuleManager().registry();
    }
}
