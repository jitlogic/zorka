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

package com.jitlogic.zorka.core;

import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.http.HttpServer;
import com.jitlogic.zorka.common.http.HttpService;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.stats.ValGetter;
import com.jitlogic.zorka.common.util.AgentThreadFactory;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.integ.zabbix.*;
import com.jitlogic.zorka.core.mbeans.AttrGetter;
import com.jitlogic.zorka.core.metrics.FamilyKeys;
import com.jitlogic.zorka.core.metrics.MetricCollector;
import com.jitlogic.zorka.core.metrics.MetricRowSource;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.MetricSubscriptions;
import com.jitlogic.zorka.common.tracedata.MetricsRegistry;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.spy.*;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.core.integ.*;
import com.jitlogic.zorka.core.mbeans.MBeanServerRegistry;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.ltracer.LTracerLib;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.stracer.STraceBufManager;
import com.jitlogic.zorka.core.spy.stracer.STracer;
import com.jitlogic.zorka.core.spy.stracer.STracerLib;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import com.jitlogic.zorka.core.spy.tuner.ZtxMatcherSet;
import com.jitlogic.zorka.core.util.DaemonThreadFactory;
import com.jitlogic.zorka.core.integ.TcpService;
import com.jitlogic.zorka.core.integ.TcpSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.core.ext.ExtensionManager;
import com.jitlogic.zorka.core.mod.ModuleListener;
import com.jitlogic.zorka.core.mod.ModuleManager;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.mod.ModuleSlot;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;

import static com.jitlogic.zorka.core.AgentConfigProps.*;

/**
 * This method binds together all components to create fuunctional Zorka agent. It is responsible for
 * initializing all subsystems (according to property values in zorka configuration file) and starting
 * all service threads if necessary. It retains references to created components and maintains reference
 * to MBean server registry and its own instance singletons.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class AgentInstance implements ZorkaService {

    /**
     * Logger
     */
    private final Logger log = LoggerFactory.getLogger(this.getClass());

    /**
     * MBean server registry
     */
    private MBeanServerRegistry mBeanServerRegistry;

    /**
     * Handles accepted connections.
     */
    private ThreadPoolExecutor connExecutor;

    /**
     * Runs Zabbix requests (called from connection handlers).
     */
    private ExecutorService mainExecutor;

    /**
     * Runs the connections of the built-in HTTP server, which wait for their clients: kept apart from the Zabbix
     * requests, so that no client can hold those up.
     */
    private ExecutorService httpExecutor;

    /**
     * Handles scheduled tasks
     */
    private ScheduledExecutorService scheduledExecutor;
    
    /**
     * Reference to zabbix active agent object - one that handles zabbix active requests and passes them to the key dispatcher
     */
    private ZabbixActiveAgent zabbixActiveAgent;
    
    private TcpSessionFactory zabbixAgentConnectionHandler;

    private TcpService zabbixAgentService;

    /**
     * Reference to zorka library - basic agent functions, core 'zorka.*' Zabbix Keys
     */
    private ZorkaLib zorkaLib;

    /**
     * Reference to zabbix library - core 'zabbix.*' Zabbix Keys
     */
    private ZabbixLib zabbixLib;

    /**
     * Reference to spy library - builds spy definitions
     */
    private SpyLib spyLib;

    /**
     * Tracer library
     */
    private TracerLib tracerLib;

    /**
     * Reference to syslog library
     */
    private SyslogLib syslogLib;

    private MetricStore metricStore;

    private MetricCollector metricCollector;

    private MetricSubscriptions metricSubscriptions;

    private UtilLib utilLib;

    private JmxLib jmxLib;

    /**
     * Reference to ranking and metrics processing library.
     */
    private PerfMonLib perfMonLib;

    private MethodCallStatistics stats = new MethodCallStatistics();

    private MetricsRegistry metricsRegistry;

    private SymbolRegistry symbolRegistry;

    private ZtxMatcherSet tracerMatcherSet;

    private TracerTuner tracerTuner;

    private Tracer tracer;

    /** Longest wait at JVM exit for the trace outputs, in milliseconds. */
    private static final long EXIT_FLUSH_MS = 2000;

    /** The shutdown hook that {@link #flushTracesAtExit} has registered; null when there is none. */
    private Thread exitHook;

    private SpyClassTransformer classTransformer;

    private DispatchingSubmitter submitter;

    private AgentConfig config;

    private SpyRetransformer retransformer;

    private STraceBufManager bufManager;

    private SpyStateShelfSet spyStateShelfSet;

    private HttpService httpService;

    private final ModuleManager moduleManager;

    /** Extensions: loaded at start, their catalogs read by every registry build after the built-in ones. */
    private final ExtensionManager extensionManager;

    /** Zabbix Keys: core ones registered by {@link #getZabbixKeyRegistry()}, Module ones by a Module listener. */
    private final ZabbixKeyRegistry zabbixKeyRegistry = new ZabbixKeyRegistry();

    private boolean coreZabbixKeysRegistered;

    private ZabbixKeyDispatcher zabbixKeyDispatcher;

    public AgentInstance(AgentConfig config, SpyRetransformer retransformer) {
        this(config, retransformer, Collections.<ModuleCatalog>emptyList());
    }

    /**
     * @param catalogs built-in Module Catalogs, in order
     */
    public AgentInstance(AgentConfig config, SpyRetransformer retransformer, List<ModuleCatalog> catalogs) {
        this.config = config;
        this.retransformer = retransformer;
        this.moduleManager = new ModuleManager(this, catalogs);
        this.extensionManager = new ExtensionManager(config, catalogs);
        this.moduleManager.setExtraCatalogs(extensionManager::catalogs);
        // Runs on the ZORKA-ext thread. The registry is read before the status: a reload sets the Extension back to
        // LOADED before it builds the new registry, so a stop racing a reload stops the old registry's Modules (which
        // the reload stops anyway) or nothing, never the new registry's.
        this.extensionManager.setStopAction(ext -> {
            ModuleRegistry r = moduleManager.registry();
            if (r != null && ext.isTripped()) {
                r.stop(ext);
            }
        });
        // Uses the final registry only: Modules are created under the Module Registry lock.
        this.moduleManager.addListener(new ModuleListener() {
            @Override
            public void created(ModuleSlot slot) {
                zabbixKeyRegistry.registerModule(slot.id(), slot.module(), slot.faults());
            }

            @Override
            public void stopped(ModuleRegistry registry) {
                zabbixKeyRegistry.dropModuleKeys();
            }
        });
    }


    /**
     * Initializes the loggers and starts the rest of the agent: for callers that register no transformer.
     */
    public void start() {
        config.initLoggers();
        startModules();
    }


    /**
     * Starts everything after the loggers: Zabbix Keys, Extensions, Modules, diagnostics, exit flush. The caller has
     * initialized the loggers and, if it instruments, registered the class transformer: the retransformations that
     * the definitions of the Modules ask for have no effect before that.
     */
    public void startModules() {

        // Core keys first, so that a Module can never take a core name.
        getZabbixKeyRegistry();

        LegacyConfig.warn(config);
        extensionManager.start();
        moduleManager.start();

        if (config.boolCfg("zorka.diagnostics", true)) {
            createZorkaDiagMBean();
        }

        flushTracesAtExit();
    }


    public void createZorkaDiagMBean() {
        String mbeanName = config.get(ZORKA_DIAGNOSTICS_MBEAN).trim();

        MBeanServerRegistry registry = getMBeanServerRegistry();

        registry.getOrRegister("java", mbeanName, "Version",
                config.stringCfg("zorka.version", "unknown"), "Agent Diagnostics");


        for (int i = 0; i < AgentDiagnostics.numCounters(); i++) {
            final int counter = i;
            registry.getOrRegister("java", mbeanName, AgentDiagnostics.getName(counter),
                    new ValGetter() {
                        @Override
                        public Object get() {
                            return AgentDiagnostics.get(counter);
                        }
                    });

        }

        registry.getOrRegister("java", mbeanName, "SymbolsCreated",
                new AttrGetter(getSymbolRegistry(), "size()"));

        registry.getOrRegister("java", mbeanName, "stats", stats);
    }


    public AgentConfig getConfig() {
        return config;
    }


    /**
     * @return Extensions of this agent (one manager for the life of the JVM)
     */
    public ExtensionManager getExtensionManager() {
        return extensionManager;
    }


    /**
     * @return Module side of the agent: current Module Registry, listeners
     */
    public ModuleManager getModuleManager() {
        return moduleManager;
    }


    public synchronized ZtxMatcherSet getTracerMatcherSet() {
        if (tracerMatcherSet == null) {

            // Null without a home directory: then exclusions live in memory only.
            File ztxDir = config.hasCfg(TRACER_TUNER_DIR_PROP)
                    ? new File(config.stringCfg(TRACER_TUNER_DIR_PROP, null))
                    : config.homeFile(TRACER_TUNER_DIR_DEFV);

            File ztxLog = null;
            if (ztxDir != null) {
                ztxLog = config.hasCfg(TRACER_TUNER_XLOG_PROP)
                        ? new File(config.stringCfg(TRACER_TUNER_XLOG_PROP, null))
                        : new File(ztxDir, TRACER_TUNER_XLOG_DEFV);
            } else if (config.hasCfg(TRACER_TUNER_XLOG_PROP)) {
                config.missingDir(TRACER_TUNER_XLOG_PROP, TRACER_TUNER_DIR_PROP);
            }

            tracerMatcherSet = new ZtxMatcherSet(ztxDir, ztxLog, getSymbolRegistry(),
                    false, config.boolCfg(TRACER_TUNER_ZTX_SCAN_PROP, TRACER_TUNER_ZTX_SCAN_DEFV));
        }
        return tracerMatcherSet;
    }


    public synchronized MetricsRegistry getMetricsRegistry() {
        if (metricsRegistry == null) {
            metricsRegistry = new MetricsRegistry();
        }
        return metricsRegistry;
    }


    public synchronized SymbolRegistry getSymbolRegistry() {
        if (symbolRegistry == null) {
            symbolRegistry = new AgentSymbolRegistry();
        }
        return symbolRegistry;
    }


    private synchronized ThreadPoolExecutor getConnExecutor() {
        if (connExecutor == null) {
            int rt = config.intCfg(ZORKA_REQ_THREADS_PROP, ZORKA_REQ_THREADS_DEFV);
            connExecutor = new ThreadPoolExecutor(rt, rt, 1000, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<Runnable>(config.intCfg(ZORKA_REQ_QUEUE_PROP, ZORKA_REQ_QUEUE_DEFV)),
                    new DaemonThreadFactory("ZORKA-conn-pool"));
        }
        return connExecutor;
    }


    private synchronized ExecutorService getMainExecutor() {
        if (mainExecutor == null) {
            int rt = config.intCfg(ZORKA_REQ_THREADS_PROP, ZORKA_REQ_THREADS_DEFV);
            mainExecutor = new ThreadPoolExecutor(rt, rt, 1000, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<Runnable>(config.intCfg(ZORKA_REQ_QUEUE_PROP, ZORKA_REQ_QUEUE_DEFV)),
                    new DaemonThreadFactory("ZORKA-main-pool"));
        }
        return mainExecutor;
    }

    /**
     * A thread for each connection the HTTP server serves at once; threads come as needed and end after 60 s without
     * work. As many connections wait for one as the request pool, which served them before, takes in all.
     */
    private synchronized ExecutorService getHttpExecutor() {
        if (httpExecutor == null) {
            int waiting = config.intCfg(ZORKA_REQ_THREADS_PROP, ZORKA_REQ_THREADS_DEFV)
                    + config.intCfg(ZORKA_REQ_QUEUE_PROP, ZORKA_REQ_QUEUE_DEFV);
            ThreadPoolExecutor pool = new ThreadPoolExecutor(HttpServer.MAX_CONNECTIONS, HttpServer.MAX_CONNECTIONS,
                    60, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(waiting),
                    new DaemonThreadFactory("ZORKA-http-pool"));
            pool.allowCoreThreadTimeOut(true);
            httpExecutor = pool;
        }
        return httpExecutor;
    }

    private synchronized ScheduledExecutorService getScheduledExecutor() {
        if (scheduledExecutor == null) {
            int rt = config.intCfg(ZORKA_REQ_THREADS_PROP, ZORKA_REQ_THREADS_DEFV);
            scheduledExecutor = Executors.newScheduledThreadPool(rt, new DaemonThreadFactory("ZORKA-thread-pool"));
        }
        return scheduledExecutor;
    }


    public synchronized STraceBufManager getBufManager() {
        if (bufManager == null) {
            bufManager = new STraceBufManager(
                    getConfig().intCfg(TRACER_CHUNK_SIZE_PROP, TRACER_CHUNK_SIZE_DEFV),
                    getConfig().intCfg(TRACER_CHUNK_MAX_PROP, TRACER_CHUNK_MAX_DEFV));
        }
        return bufManager;
    }

    public synchronized TracerTuner getTracerTuner() {
        if (tracerTuner == null) {
            if (config.boolCfg(TRACER_TUNER_PROP, TRACER_TUNER_DEFV)) {
                log.info("Enabling automatic tracer tuner.");
                long interval = config.longCfg(TRACER_TUNER_HANDOVER_INTERVAL_PROP,
                        TRACER_TUNER_HANDOVER_INTERVAL_DEFV);
                long minCalls = config.longCfg(TRACER_TUNER_HANDOVER_MIN_CALLS_PROP,
                        TRACER_TUNER_HANDOVER_MIN_CALLS_DEFV);
                TraceHandler.setTuningDefaultExchInterval(interval * 1000000L);
                TraceHandler.setTuningExchangeMinCalls(minCalls);
                log.info("Tracer tuner hand-over: interval={}ms, min.calls={}", interval, minCalls);
                tracerTuner = new TracerTuner(getConfig(), getSymbolRegistry(), getRetransformer(), getTracerMatcherSet());
                tracerTuner.start();
            }
        }
        return tracerTuner;
    }

    public synchronized Tracer getTracer() {
        if (tracer == null) {
            if (TRACER_TYPE_STREAMING.equals(config.stringCfg(TRACER_TYPE_PROP, TRACER_TYPE_LOCAL))) {
                log.info("STREAMING tracer selected.");
                tracer = new STracer(config, getTracerMatcherSet(), getSymbolRegistry(), getTracerTuner(), getBufManager());
                MainSubmitter.setTracer(tracer);
            } else {
                log.info("LOCAL tracer selected.");
                int asyncMax = config.intCfg(TRACER_ASYNC_MAX_PROP, TRACER_ASYNC_MAX_DEFV);
                long asyncTimeout = config.longCfg(TRACER_ASYNC_TIMEOUT_PROP, TRACER_ASYNC_TIMEOUT_DEFV);
                LTracer ltracer = new LTracer(getTracerMatcherSet(), getSymbolRegistry(), getTracerTuner(),
                        new AsyncTable(asyncMax, asyncTimeout * 1000000L, System::nanoTime));
                ltracer.setAsyncEnabled(config.boolCfg(TRACER_PROP, TRACER_DEFV));
                ltracer.setQueueNames(config.nameOf("tracer.net.http.qlen"), config.nameOf("tracer.net.qlen"));
                tracer = ltracer;
                MainSubmitter.setTracer(tracer);
            }
        }
        return tracer;
    }


    public synchronized SpyRetransformer getRetransformer() {
        return retransformer;
    }


    public synchronized SpyClassTransformer getClassTransformer() {
        if (classTransformer == null) {
            classTransformer = new SpyClassTransformer(
                getSymbolRegistry(),
                getTracer(),
                getConfig(),
                stats, getRetransformer());
            classTransformer.setModuleManager(moduleManager);
        }
        return classTransformer;
    }

    public synchronized DispatchingSubmitter getSubmitter() {
        if (submitter == null) {
            submitter = new DispatchingSubmitter(getClassTransformer());
        }
        return submitter;
    }

    /**
     * @return the Zabbix Keys of this agent; core keys (ZorkaLib, PerfMonLib, ZabbixLib) are registered
     */
    public synchronized ZabbixKeyRegistry getZabbixKeyRegistry() {
        if (!coreZabbixKeysRegistered) {
            coreZabbixKeysRegistered = true;
            zabbixKeyRegistry.registerCore(getZorkaLib());
            zabbixKeyRegistry.registerCore(getPerfMonLib());
            zabbixKeyRegistry.registerCore(getZabbixLib());
            zabbixKeyRegistry.registerCore(extensionManager);
        }
        return zabbixKeyRegistry;
    }

    /**
     * @return dispatcher of Zabbix requests to Zabbix Keys
     */
    public synchronized ZabbixKeyDispatcher getZabbixKeyDispatcher() {
        if (zabbixKeyDispatcher == null) {
            long timeout = config.longCfg(ZORKA_REQ_TIMEOUT_PROP, ZORKA_REQ_TIMEOUT_DEFV);
            zabbixKeyDispatcher = new ZabbixKeyDispatcher(getZabbixKeyRegistry(),
                    config.stringCfg(ZORKA_PREFIX_PROP, null), getConnExecutor(), getMainExecutor(), timeout);
        }
        return zabbixKeyDispatcher;
    }

    public synchronized ZabbixActiveAgent getZabbixActiveAgent() {
        if (zabbixActiveAgent == null) {
            zabbixActiveAgent = new ZabbixActiveAgent(config, getZabbixKeyDispatcher(), getScheduledExecutor());
        }
        return zabbixActiveAgent;
    }

    /**
     * Starts the Zabbix active agent with the current settings; called by the Zabbix Module each time it is created.
     * Creates the agent when there is none (its constructor reads the settings), otherwise restarts it, so the
     * settings are read exactly once per call.
     *
     * @return the started active agent
     */
    public synchronized ZabbixActiveAgent startZabbixActiveAgent() {
        if (zabbixActiveAgent == null) {
            getZabbixActiveAgent().start();
        } else {
            zabbixActiveAgent.restart();
        }
        return zabbixActiveAgent;
    }

    public synchronized TcpSessionFactory getZabbixAgentConnectionHandler() {
        if (zabbixAgentConnectionHandler == null) {
            zabbixAgentConnectionHandler = new ZabbixConnectionHandler(getZabbixKeyDispatcher());
        }
        return zabbixAgentConnectionHandler;
    }

    public synchronized TcpService getZabbixAgentService() {
        if (zabbixAgentService == null) {
            zabbixAgentService = new TcpService(config, getConnExecutor(), getZabbixAgentConnectionHandler(),
                    "zabbix", "127.0.0.1", 10055, getZabbixKeyDispatcher().getTimeout());
        }
        return zabbixAgentService;
    }


    public synchronized ZorkaLib getZorkaLib() {
        if (zorkaLib == null) {
            zorkaLib = new ZorkaLib(this);
        }
        return zorkaLib;
    }


    public synchronized ZabbixLib getZabbixLib() {
        if (zabbixLib == null) {
            zabbixLib = new ZabbixLib(getMBeanServerRegistry(), config);
        }
        return zabbixLib;
    }


    public synchronized JmxLib getJmxLib() {
        if (jmxLib == null) {
            jmxLib = new JmxLib(getZorkaLib(), getZabbixLib());
        }
        return jmxLib;
    }


    public synchronized UtilLib getUtilLib() {
        if (utilLib == null) {
            utilLib = new UtilLib();
        }
        return utilLib;
    }


    /**
     * Returns reference to syslog library.
     *
     * @return instance of syslog library
     */
    public synchronized SyslogLib getSyslogLib() {

        if (syslogLib == null) {
            syslogLib = new SyslogLib(config);
        }

        return syslogLib;
    }


    /**
     * Returns reference to Spy library
     *
     * @return instance of spy library
     */
    public synchronized SpyLib getSpyLib() {

        if (spyLib == null) {
            spyLib = new SpyLib(getClassTransformer(), getMBeanServerRegistry(), getRetransformer(), getSpyStateShelfSet());
        }

        return spyLib;
    }


    /**
     * Returns the store of the metrics Modules declare through the metrics API: one per agent.
     *
     * @return the metric store
     */
    public synchronized MetricStore getMetricStore() {

        if (metricStore == null) {
            metricStore = new MetricStore(() -> config.intCfg(METRICS_SERIES_MAX_PROP, METRICS_SERIES_MAX_DEFV),
                    config.nameOf(METRICS_SERIES_MAX_PROP));
            metricSubscriptions = new MetricSubscriptions(MetricRowSource.NONE);
            metricCollector = new MetricCollector(metricStore, getSymbolRegistry().symbolId(MetricCollector.LABEL),
                    () -> config.intCfg(METRICS_INTERVAL_PROP, METRICS_INTERVAL_DEFV),
                    () -> config.intCfg(METRICS_DELAY_PROP, METRICS_DELAY_DEFV),
                    config.nameOf(METRICS_INTERVAL_PROP), metricSubscriptions);
            metricStore.addListener(metricCollector);
            // The final registry field, not getZabbixKeyRegistry(): listeners run under the store lock.
            metricStore.addListener(new FamilyKeys(zabbixKeyRegistry));
        }

        return metricStore;
    }


    /**
     * Returns the collector of the declared metrics: scheduled while metrics exist; exports only with a sink set.
     *
     * @return the metric collector
     */
    public synchronized MetricCollector getMetricCollector() {
        getMetricStore();
        return metricCollector;
    }


    /**
     * Returns the subscribers of the declared metrics: only the Embedded Agent lets anyone subscribe.
     *
     * @return the metric subscriptions
     */
    public synchronized MetricSubscriptions getMetricSubscriptions() {
        getMetricStore();
        return metricSubscriptions;
    }


    /**
     * Returns reference to tracer library.
     *
     * @return instance of tracer library
     */
    public synchronized TracerLib getTracerLib() {

        if (tracerLib == null) {
            if (tracer instanceof LTracer) {
                tracerLib = new LTracerLib(getSymbolRegistry(), getMetricsRegistry(), getTracer(), config, stats);
            } else {
                tracerLib = new STracerLib(getSymbolRegistry(), getMetricsRegistry(), getTracer(), config, stats);
            }
        }

        return tracerLib;
    }

    /**
     * Returns reference to rank processing & metrics
     *
     * @return instance of perfmon library
     */
    public synchronized PerfMonLib getPerfMonLib() {

        if (perfMonLib == null) {
            perfMonLib = new PerfMonLib(getSymbolRegistry(), getMetricsRegistry(),
                    getTracer(), getMBeanServerRegistry(), getZorkaLib(), stats);
        }

        return perfMonLib;
    }

    public synchronized SpyStateShelfSet getSpyStateShelfSet() {
        if (spyStateShelfSet == null) {
            spyStateShelfSet = new SpyStateShelfSet();
        }
        return spyStateShelfSet;
    }

    /**
     * Returns reference to mbean server registry.
     *
     * @return mbean server registry reference of null (if not yet initialized)
     */
    public synchronized MBeanServerRegistry getMBeanServerRegistry() {

        if (mBeanServerRegistry == null) {
            mBeanServerRegistry = new MBeanServerRegistry();
        }

        return mBeanServerRegistry;
    }

    /**
     * Returns built-in HTTP server. If zorka.http = no, will always return null.
     *
     */
    public synchronized HttpService getHttpService() {
        if (httpService == null && config.boolCfg("zorka.http", false)) {
            httpService = new HttpService("http",
                    config.mapCfg("zorka.http", "tls", "no"),
                    getHttpExecutor(), stats, config.nameOf("zorka.http.tls", "http.tls"));
            httpService.start();
        }
        return httpService;
    }


    /**
     * With the tracer on, makes the JVM wait at its exit until the trace outputs have sent what they hold, 2 s at most:
     * their threads are daemons. Later calls do nothing while the hook is registered. {@link #shutdown()} removes it,
     * and a later {@link #restart()} registers one again if the tracer is on.
     */
    private synchronized void flushTracesAtExit() {
        if (exitHook != null || !config.boolCfg(TRACER_PROP, TRACER_DEFV)) {
            return;
        }
        Tracer t = getTracer();
        try {
            Thread hook = AgentThreadFactory.newThread(() -> t.drain(EXIT_FLUSH_MS), "zorka-exit-flush");
            addShutdownHook(hook);
            exitHook = hook;
        } catch (IllegalStateException e) {
            log.debug("The JVM is exiting already: no flush of traces at exit.");
        }
    }

    /** Registers the hook with the JVM; tests override it. */
    protected void addShutdownHook(Thread hook) {
        Runtime.getRuntime().addShutdownHook(hook);
    }

    /** Takes a hook back from the JVM; tests override it. */
    protected void removeShutdownHook(Thread hook) {
        Runtime.getRuntime().removeShutdownHook(hook);
    }


    @Override
    public void shutdown() {

        log.info("Shutting down agent ...");

        // Before taking this monitor: Module constructors hold the registry lock and call synchronized getters.
        moduleManager.stop();

        synchronized (this) {
            // First, so that a service that fails to stop does not leave the hook (and the Tracer) with the JVM.
            removeExitHook();
            shutdownServices();
        }
    }


    private void removeExitHook() {
        if (exitHook == null) {
            return;
        }
        try {
            removeShutdownHook(exitHook);
        } catch (IllegalStateException e) {
            log.debug("The JVM is exiting already: the flush of traces at exit stays registered.");
        }
        exitHook = null;
    }


    private void shutdownServices() {

        tracer.clearMatchers();
        tracer.shutdown();

        if (zorkaLib != null) {
            zorkaLib.shutdown();
        }

        if (zabbixLib != null) {
            zabbixLib.shutdown();
        }

        if (syslogLib != null) {
            syslogLib.shutdown();
        }

        if (zabbixAgentService != null) {
            zabbixAgentService.shutdown();
        }
        
        if (zabbixActiveAgent != null) {
        	zabbixActiveAgent.shutdown();
        }

        // Dropped, not kept: a stopped server does not start again. The Modules of a reload get new ones, built with
        // the reloaded settings and with no endpoints of the old ones.
        if (httpService != null) {
            httpService.shutdown();
            httpService = null;
        }
    }


    public void restart() {
        log.info("Reloading agent configuration...");
        // Cleared first: errors counted while reading the configuration below stay counted, as at a start.
        AgentDiagnostics.clear(AgentDiagnostics.CONFIG_ERRORS);
        config.reload();
        if (getTracer() instanceof LTracer) {
            // Async Spans follow the "tracer" flag across a reload; their bounds are read when the tracer is created
            ((LTracer) getTracer()).setAsyncEnabled(config.boolCfg(TRACER_PROP, TRACER_DEFV));
        }
        // TODO reconfigure logger here
        config.initLoggers();
        log.info("Agent configuration reloaded ...");

        LegacyConfig.warn(config);
        extensionManager.reload();
        moduleManager.start();
        long l = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        log.info("Configuration reloaded, Modules created ({} configuration errors).", l);
        log.info("Number of matchers in tracer configuration: {}", tracer.getMatcherSet().getMatchers().size());
        flushTracesAtExit();
    }

    public void reload() {
        PatternMatcherSet oldSet = getTracer().getMatcherSet().getPatternMatcherSet();
        SpyClassTransformer transformer = getClassTransformer();
        Set<SpyDefinition> oldSdefs = transformer.getSdefs();

        // Restart agent ...
        shutdown();
        ZorkaUtil.sleep(1000);
        restart();

        long l = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        if (l != 0) {
            log.info("Configuration errors: keeping the old tracer matchers.");
            getTracer().getMatcherSet().setPatternMatcherSet(oldSet);
        }

        if (config.boolCfg(MODULES_AUTO_PROP, MODULES_AUTO_DVAL)) {
            Class[] allLoadedClasses = getRetransformer().getAllLoadedClasses();
            log.info("Probing for Module Triggers ({} classes to be probed).", allLoadedClasses.length);
            moduleManager.replayTriggers(allLoadedClasses);
        }

        PatternMatcherSet newSet = getTracer().getMatcherSet().getPatternMatcherSet();
        log.info("Reinstrumenting classes for tracer ...");
        getRetransformer().retransform(oldSet, newSet, false);
        log.info("Checking for old sdefs to be removed...");
        int removed = 0;
        for (SpyDefinition sdef : oldSdefs) {
            if (sdef == transformer.getSdef(sdef.getName())) {
                transformer.remove(sdef);
                removed++;
            }
        }
        log.info("Number of sdefs removed: {}", removed);

    }
}
