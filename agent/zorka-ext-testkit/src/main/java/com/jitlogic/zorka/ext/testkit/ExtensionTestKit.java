package com.jitlogic.zorka.ext.testkit;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionManifest;
import com.jitlogic.zorka.core.ext.policy.PolicyCheck;
import com.jitlogic.zorka.core.ext.policy.PolicyViolation;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.spy.SpyClassLookup;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcherSet;
import com.jitlogic.zorka.core.spy.SpyRetransformer;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs the Modules of an Extension against a real agent core, without bytecode instrumentation: the Module Registry,
 * Module Triggers, the production guard and trip, Zabbix Keys and Policy Check are the agent's own. Uses no test
 * framework.
 *
 * <pre>
 * try (ExtensionTestKit kit = ExtensionTestKit.forCatalog("myext", new MyCatalog()).start()) {
 *     kit.trigger("com.example.app.Controller");
 *     ...
 * }
 * </pre>
 *
 * <p>A kit is created unstarted by {@link #forCatalog} or {@link #forJar}; {@link #config} works only before
 * {@link #start()}, every other member (except the static ones) only between {@link #start()} and {@link #stop()}.
 * The core keeps static state (the tracer entry point, the log trapper): have <strong>one started kit at a time per
 * JVM</strong>, and stop it ({@link #close()}) when the test ends.</p>
 */
public final class ExtensionTestKit implements AutoCloseable {

    private final String extId;
    private final ModuleCatalog catalog;
    private final File jar;
    private final Properties config = new Properties();

    /** The stages a processor chain of a spy definition runs at. */
    public enum Stage {
        ENTER(Spy.ON_ENTER), RETURN(Spy.ON_RETURN), ERROR(Spy.ON_ERROR), SUBMIT(Spy.ON_SUBMIT);

        private final int index;

        Stage(int index) {
            this.index = index;
        }
    }

    private static final long TRIP_WAIT_MILLIS = 5000;
    private static final String NOT_SUPPORTED = "ZBX_NOTSUPPORTED";

    private AgentInstance agent;
    private File home;
    private boolean started;
    private boolean stopped;

    private final List<String> lines = Collections.synchronizedList(new ArrayList<String>());
    private ZorkaTrapper previousTrapper;
    private ZorkaTrapper capturingTrapper;
    private volatile boolean capturing;
    private ExecutorService keyExecutor;
    private ZabbixKeyDispatcher dispatcher;
    private Map<String, Object> traceAttrs = Collections.emptyMap();

    private ExtensionTestKit(String extId, ModuleCatalog catalog, File jar) {
        this.extId = extId;
        this.catalog = catalog;
        this.jar = jar;
    }

    /**
     * A kit for a catalog from the class path: the catalog is attached as Extension {@code extId} (no jar, class
     * loader or Policy Check).
     *
     * @param extId   Extension id; the Module ids of the catalog start with {@code extId + "/"}
     * @param catalog the Extension's catalog
     */
    public static ExtensionTestKit forCatalog(String extId, ModuleCatalog catalog) {
        if (extId == null || catalog == null) {
            throw new IllegalArgumentException("extId and catalog are required");
        }
        return new ExtensionTestKit(extId, catalog, null);
    }

    /**
     * A kit for an Extension jar, loaded through the real loader: the jar is copied to a temporary
     * {@code zorka.ext.dir} and the id from its manifest is listed in {@code extensions}. A jar the loader refuses
     * does not make {@link #start()} fail: check {@code extension().status()}.
     *
     * @throws IllegalArgumentException when the jar cannot be read or its manifest has no Extension id
     */
    public static ExtensionTestKit forJar(File jar) {
        try {
            String id = ExtensionManifest.read(jar).id();
            if (id == null) {
                throw new IllegalArgumentException(jar + " has no " + ExtensionManifest.ID);
            }
            return new ExtensionTestKit(id, null, jar);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read " + jar + ": " + e, e);
        }
    }

    /**
     * Sets a configuration key, applied last (after the kit's own keys). Call before {@link #start()}, e.g.
     * {@code config("ext.error.limit", "2")}.
     *
     * @return this kit
     * @throws IllegalStateException after {@link #start()}
     */
    public ExtensionTestKit config(String key, String value) {
        if (started) {
            throw new IllegalStateException("config must be set before start()");
        }
        config.setProperty(key, value);
        return this;
    }

    /**
     * Builds and starts the agent: registry mode with no Module listed (Modules are created by
     * {@link #trigger}, {@link #module} or the Extension's own listing), local tracer on, Zabbix, HTTP, outputs and
     * the diagnostics MBean off.
     *
     * @return this kit
     * @throws IllegalStateException when started before
     */
    public ExtensionTestKit start() {
        if (started) {
            throw new IllegalStateException("kit already started");
        }
        started = true;
        try {
            home = Files.createTempDirectory("zorka-ext-testkit").toFile();
            Properties props = baseProperties();
            for (String k : config.stringPropertyNames()) {
                props.setProperty(k, config.getProperty(k));
            }

            AgentConfig.persistent = false;
            SpyClassLookup.INSTANCE = new SpyClassLookup();
            agent = new AgentInstance(new AgentConfig(props), new NoRetransformer(), Collections.<ModuleCatalog>emptyList());
            if (catalog != null) {
                agent.getExtensionManager().attach(extId, "classpath", catalog);
            }
            capturingTrapper = new CapturingTrapper();
            previousTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(capturingTrapper);
            capturing = true; // not before: the swap replays what the old memory trapper held (of earlier kits too)
            agent.start();
        } catch (IOException e) {
            stop();
            throw new UncheckedIOException(e);
        } catch (RuntimeException | Error e) {
            stop();
            throw e;
        }
        return this;
    }

    private Properties baseProperties() throws IOException {
        Properties p = ZorkaConfig.defaultProperties(AgentConfig.DEFAULT_CONF_PATH);
        p.setProperty("zorka.home.dir", home.getPath());
        p.setProperty("zorka.hostname", "test");
        p.setProperty("zorka.log.file", "no");
        p.setProperty("zorka.log.console", "no");
        p.setProperty("zorka.diagnostics", "no");
        p.setProperty("spy", "yes");
        p.setProperty("zabbix", "no");
        p.setProperty("zabbix.active", "no");
        p.setProperty("syslog", "no");
        p.setProperty("tracer", "yes");
        p.setProperty("tracer.net", "no");
        p.setProperty("tracer.file", "no");
        p.setProperty("scripts", "");
        p.setProperty("scripts.auto", "no");
        p.setProperty("modules", "");
        p.setProperty("modules.auto", "yes");
        if (jar != null) {
            File extDir = new File(home, "ext");
            if (!extDir.mkdirs()) {
                throw new IOException("Cannot create " + extDir);
            }
            Files.copy(jar.toPath(), new File(extDir, jar.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
            p.setProperty("zorka.ext.dir", extDir.getPath());
            p.setProperty("extensions", extId);
        }
        return p;
    }

    /**
     * Stops the agent (the Module Registry stops Modules in reverse creation order, running their stop hooks) and
     * deletes the temporary directories. Idempotent; {@link #logLines()} still works afterwards.
     */
    public void stop() {
        if (stopped) {
            return;
        }
        stopped = true;
        try {
            if (agent != null) {
                agent.shutdown();
            }
        } finally {
            if (capturingTrapper != null) {
                ZorkaLoggerFactory.getInstance().swapTrapper(previousTrapper);
            }
            if (keyExecutor != null) {
                keyExecutor.shutdownNow();
            }
            MainSubmitter.setTracer(null);
            if (home != null) {
                try {
                    ZorkaUtil.rmrf(home);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
    }

    /** Same as {@link #stop()}. */
    @Override
    public void close() {
        stop();
    }

    private AgentInstance agent() {
        if (!started || stopped || agent == null) {
            throw new IllegalStateException(stopped ? "kit is stopped" : "kit is not started");
        }
        return agent;
    }

    private ModuleRegistry registry() {
        ModuleRegistry r = agent().getModuleManager().registry();
        if (r == null) {
            throw new IllegalStateException("no module registry");
        }
        return r;
    }

    /** @return the Extension under test: status, errors, class loader */
    public Extension extension() {
        return agent().getExtensionManager().extension(extId);
    }

    // Policy

    /**
     * Checks an Extension jar or a directory of class files against the Policy Check of the loader.
     *
     * @return the violations, none when the Extension would pass
     */
    public static List<PolicyViolation> policy(File jarOrClassesDir) {
        try {
            PolicyCheck check = PolicyCheck.extensionPolicy();
            return jarOrClassesDir.isDirectory() ? check.checkDirectory(jarOrClassesDir) : check.checkJar(jarOrClassesDir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Fails when the Policy Check finds violations.
     *
     * @throws AssertionError listing every violation, one per line
     */
    public static void assertPolicy(File jarOrClassesDir) {
        List<PolicyViolation> violations = policy(jarOrClassesDir);
        if (!violations.isEmpty()) {
            StringBuilder sb = new StringBuilder("Policy Check failed for " + jarOrClassesDir + ":");
            for (PolicyViolation v : violations) {
                sb.append('\n').append(v);
            }
            throw new AssertionError(sb.toString());
        }
    }

    // Modules and spy definitions

    /**
     * Probes a class name as the agent does when the application loads that class.
     *
     * @return ids of the Modules this probe created
     */
    public List<String> trigger(String className) {
        List<String> before = registry().ids();
        agent().getModuleManager().probe(className);
        List<String> created = registry().ids();
        created.removeAll(before);
        return created;
    }

    /**
     * Returns a Module, creating it first when needed.
     *
     * @throws com.jitlogic.zorka.api.ModuleException when the id is unknown or the Module fails to start
     */
    public AgentModule module(String id) {
        return registry().create(id);
    }

    /** @return names of the registered spy definitions, sorted */
    public List<String> spyDefinitions() {
        Set<String> names = new TreeSet<String>();
        for (SpyDefinition sdef : agent().getClassTransformer().getSdefs()) {
            names.add(sdef.getName());
        }
        return new ArrayList<String>(names);
    }

    /**
     * Tells whether a registered spy definition would instrument a method, by class and method name only (not by
     * signature, annotations or superclasses).
     *
     * @throws IllegalArgumentException when there is no such definition
     */
    public boolean matches(String sdef, String className, String method) {
        SpyMatcherSet set = sdef(sdef).getMatcherSet();
        return set.classMatch(className) && set.methodMatch(className, Collections.<String>emptyList(),
                Collections.<String>emptyList(), Collections.<String>emptyList(), Spy.AC_PUBLIC, method, "", null);
    }

    private SpyDefinition sdef(String name) {
        SpyDefinition sdef = agent().getClassTransformer().getSdef(name);
        if (sdef == null) {
            throw new IllegalArgumentException("No spy definition " + name);
        }
        return sdef;
    }


    // Processor chains

    /**
     * Runs the processors of one stage of a spy definition, as the agent does when an instrumented method runs:
     * on the calling thread, in order, stopping at a processor that returns {@code null}, with the production guard
     * around Extension processors, inside a synthetic local trace (so the tracer's attribute processors work). When
     * the run trips the Extension, it returns after the asynchronous stop of its Modules has finished.
     *
     * @param sdef   name of a registered spy definition
     * @param stage  stage whose chain to run
     * @param record the spy record, as the probes of the stage would have filled it; processors change it
     * @return the record the chain ended with, or {@code null} when a processor stopped the chain
     * @throws IllegalArgumentException when there is no such definition
     * @throws IllegalStateException    when the stop of a tripped Extension did not finish in time
     */
    public Map<String, Object> run(String sdef, Stage stage, Map<String, Object> record) {
        AgentInstance a = agent();
        SpyDefinition definition = sdef(sdef);
        SymbolRegistry symbols = a.getSymbolRegistry();
        LTraceHandler handler = ((LTracer) a.getTracer()).getLtHandler();

        Map<String, Object> result = record;
        Map<String, Object> attrs = new LinkedHashMap<String, Object>();
        handler.traceEnter(symbols.methodId(ExtensionTestKit.class.getName(), "run", "()V"), System.nanoTime());
        try {
            handler.traceBegin(symbols.symbolId("ext-testkit"), System.nanoTime(), 0);
            for (com.jitlogic.zorka.api.SpyProcessor p : definition.getProcessors(stage.index)) {
                result = p.process(result);
                if (result == null) {
                    break;
                }
            }
            Map<Integer, Object> top = handler.realTop().getAttrs();
            if (top != null) {
                for (Map.Entry<Integer, Object> e : top.entrySet()) {
                    attrs.put(symbols.symbolName(e.getKey()), e.getValue());
                }
            }
        } finally {
            handler.traceReturn(System.nanoTime());
        }
        traceAttrs = Collections.unmodifiableMap(attrs);

        Extension ext = extension();
        try {
            if (ext != null && !ext.awaitStop(TRIP_WAIT_MILLIS)) {
                throw new IllegalStateException("Extension " + extId + " tripped, but its Modules did not stop in "
                        + TRIP_WAIT_MILLIS + " ms");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the stop of Extension " + extId, e);
        }
        return result;
    }

    /** @return attributes (by name) the trace of the last {@link #run} got; empty before any run */
    public Map<String, Object> traceAttrs() {
        agent();
        return traceAttrs;
    }

    // Zabbix Keys

    /**
     * Answers a Zabbix query with the agent's key dispatcher (no BSH fallback), e.g. {@code sample.requests[]}.
     * Keys exist for Modules that have been created.
     *
     * @return the key's result as text; {@code ZBX_NOTSUPPORTED} for an unknown key, a wrong argument list, an error
     *         of the key method or a tripped Extension
     */
    public synchronized String zabbix(String query) {
        AgentInstance a = agent();
        if (dispatcher == null) {
            keyExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "ext-testkit-keys");
                t.setDaemon(true);
                return t;
            });
            dispatcher = new ZabbixKeyDispatcher(a.getZabbixKeyRegistry(), null, Runnable::run, keyExecutor, 5000, null);
        }
        final AtomicReference<Object> reply = new AtomicReference<Object>();
        final CountDownLatch done = new CountDownLatch(1);
        dispatcher.dispatch(query, new ZorkaCallback() {
            @Override
            public void handleResult(Object rslt) {
                reply.set(rslt);
                done.countDown();
            }

            @Override
            public void handleError(Throwable e) {
                done.countDown();
            }
        });
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return NOT_SUPPORTED;
        }
        return reply.get() != null ? String.valueOf(reply.get()) : NOT_SUPPORTED;
    }

    // Logs

    /**
     * @return what the Extension's Modules logged through {@code ModuleContext.log()} since the kit started, one
     *         line per message: {@code <LEVEL> <moduleId>: <message>} (arguments filled in)
     */
    public List<String> logLines() {
        synchronized (lines) {
            return new ArrayList<String>(lines);
        }
    }

    /** Keeps the messages tagged with the id of one of the Extension's Modules; passes everything on. */
    private final class CapturingTrapper implements ZorkaTrapper {
        @Override
        public void trap(ZorkaLogLevel level, String tag, String msg, Throwable e, Object... args) {
            if (capturing && tag != null && tag.startsWith(extId + "/")) {
                lines.add(level + " " + tag + ": " + ZorkaTrapperLogger.format(msg, args != null ? args : new Object[0]));
            }
            ZorkaTrapper previous = previousTrapper;
            if (previous != null) {
                previous.trap(level, tag, msg, e, args);
            }
        }
    }

    /** Does nothing on retransform: the kit instruments no classes. */
    private static final class NoRetransformer implements SpyRetransformer {
        @Override
        public boolean retransform(com.jitlogic.zorka.core.spy.SpyMatcherSet oldSet,
                                   com.jitlogic.zorka.core.spy.SpyMatcherSet newSet, boolean isSdef) {
            return false;
        }

        @Override
        public boolean retransform(Set<String> classNames) {
            return false;
        }

        @Override
        public boolean isEnabled() {
            return false;
        }

        @Override
        public Class[] getAllLoadedClasses() {
            return new Class[0];
        }
    }
}
