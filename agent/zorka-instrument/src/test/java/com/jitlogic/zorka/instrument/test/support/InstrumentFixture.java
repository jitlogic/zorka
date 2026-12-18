package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.spy.SpyClassLookup;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.instrument.BuiltinModules;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.SortedMap;
import java.util.TreeMap;

import javax.management.JMException;
import javax.management.MBeanServer;
import javax.management.ObjectName;

/**
 * A fresh agent with given Module Catalogs, for tests of Modules. Uses no JUnit or other test-framework class: it
 * runs inside the recording class loader of the class loading safety tests.
 *
 * <pre>
 * try (InstrumentFixture f = InstrumentFixture.builder().modules("jdbc/pgsql").tracer(true).start()) {
 *     f.sdefs() ...
 * }
 * </pre>
 *
 * <p>Without {@link Builder#modules(String...)} the key {@code modules} is unset: the agent runs in BSH mode and
 * loads no Module (and, with the base properties, no script).</p>
 */
public final class InstrumentFixture implements AutoCloseable {

    /** Collects what the fixture starts with. */
    public static final class Builder {

        private final List<ModuleCatalog> catalogs = new ArrayList<ModuleCatalog>();
        private final Properties extra = new Properties();
        private boolean tracer;
        private boolean dtrace;
        private String modules;

        private Builder() {
        }

        /** Catalogs the agent gets, in order; {@code BuiltinModules.catalog()} when never called. */
        public Builder catalog(ModuleCatalog... catalogs) {
            this.catalogs.addAll(Arrays.asList(catalogs));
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
            if (modules != null) {
                props.setProperty("modules", modules);
            }
            for (String k : extra.stringPropertyNames()) {
                props.setProperty(k, extra.getProperty(k));
            }
            return new InstrumentFixture(home, props, cs);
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
        p.setProperty("scripts", "");
        p.setProperty("scripts.auto", "no");
        p.setProperty("modules.auto", "no");
        p.setProperty("tracer.net", "no");
        p.setProperty("tracer.file", "no");
        return p;
    }

    private final File home;
    private final AgentInstance agent;
    private final long configErrorsBefore;
    private boolean closed;

    private InstrumentFixture(File home, Properties props, List<ModuleCatalog> catalogs) {
        this.home = home;
        AgentConfig.persistent = false;
        SpyClassLookup.INSTANCE = new SpyClassLookup();
        this.configErrorsBefore = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        this.agent = new AgentInstance(new AgentConfig(props), new TestSpyRetransformer(), catalogs);
        try {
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
     * @return ids of the created Modules, in creation order (a required Module before its requirer); empty in BSH
     *         mode
     * @throws IllegalStateException after {@link #close()}
     */
    public List<String> createdModules() {
        ModuleRegistry registry = registry();
        return registry != null ? registry.ids() : Collections.<String>emptyList();
    }

    /**
     * @return the created Module of a class; null when there is none (also in BSH mode)
     * @throws IllegalStateException after {@link #close()}
     */
    public <T extends AgentModule> T module(Class<T> moduleClass) {
        ModuleRegistry registry = registry();
        return registry != null ? registry.get(moduleClass) : null;
    }

    public SymbolRegistry symbols() {
        return agent.getSymbolRegistry();
    }

    /** @return {@code CONFIG_ERRORS} counted since the fixture started */
    public long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - configErrorsBefore;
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
            unregisterZorkaBeans();
            try {
                ZorkaUtil.rmrf(home);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot delete " + home, e);
            }
        }
    }

    /**
     * Removes the {@code zorka:*} MBeans the agent registered in the platform MBean server (the {@code java} server
     * of {@code zorka.mbs.autoregister}), which outlives the agent: a later agent, or one started by another class
     * loader, would find statistics of the wrong class under the same name.
     */
    private static void unregisterZorkaBeans() {
        MBeanServer mbs = ManagementFactory.getPlatformMBeanServer();
        try {
            for (ObjectName name : mbs.queryNames(new ObjectName("zorka:*"), null)) {
                try {
                    mbs.unregisterMBean(name);
                } catch (JMException e) {
                    // already gone
                }
            }
        } catch (JMException e) {
            throw new IllegalStateException(e);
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
