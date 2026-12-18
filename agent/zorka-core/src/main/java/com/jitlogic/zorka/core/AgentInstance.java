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
import com.jitlogic.zorka.common.http.HttpService;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.stats.ValGetter;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.integ.zabbix.*;
import com.jitlogic.zorka.core.mbeans.AttrGetter;
import com.jitlogic.zorka.common.tracedata.MetricsRegistry;
import com.jitlogic.zorka.core.perfmon.PerfMonLib;
import com.jitlogic.zorka.core.spy.*;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.core.integ.*;
import com.jitlogic.zorka.core.mbeans.MBeanServerRegistry;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.ltracer.LTracerLib;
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
    private Executor connExecutor;

    /**
     * Handles BSH requests (called from connection handlers).
     */
    private ExecutorService mainExecutor;

    /**
     * Handles scheduled tasks
     */
    private ScheduledExecutorService scheduledExecutor;
    
    /**
     * Main zorka agent object - one that executes actual requests
     */
    private ZorkaBshAgent zorkaAgent;

    /**
     * Reference to zabbix active agent object - one that handles zabbix active requests and passes them to BSH agent
     */
    private ZabbixActiveAgent zabbixActiveAgent;
    
    private TcpSessionFactory zabbixAgentConnectionHandler;

    private TcpService zabbixAgentService;

    /**
     * Reference to zorka library - basic agent functions available to zorka scripts as 'zorka.*'
     */
    private ZorkaLib zorkaLib;

    /**
     * Reference to zabbix library - available to zorka scripts as 'zabbix.*' functions
     */
    private ZabbixLib zabbixLib;

    /**
     * Reference to spy library - available to zorka scripts as 'spy.*' functions
     */
    private SpyLib spyLib;

    /**
     * Tracer library
     */
    private TracerLib tracerLib;

    /**
     * Reference to syslog library - available to zorka scripts as 'syslog.*' functions
     */
    private SyslogLib syslogLib;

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

    private SpyClassTransformer classTransformer;

    private DispatchingSubmitter submitter;

    private AgentConfig config;

    private ZabbixQueryTranslator translator;

    private SpyRetransformer retransformer;

    private STraceBufManager bufManager;

    private SpyStateShelfSet spyStateShelfSet;

    private HttpService httpService;

    private HttpService httpsService;

    private final ModuleManager moduleManager;

    /** Extensions: loaded in registry mode, their catalogs read by every registry build after the built-in ones. */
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
     * Starts agent. Real startup sequence is performed here.
     */
    public void start() {

        config.initLoggers();

        initBshLibs();

        // Core keys first, so that a Module can never take a core name.
        getZabbixKeyRegistry();

        if (moduleManager.refreshMode()) {
            log.info("Registry mode: creating modules, no BSH scripts loaded.");
            zorkaAgent.markInitialized();
            extensionManager.start();
            moduleManager.start();
        } else {
            warnExtensionsWithoutModules();
            zorkaAgent.initialize();
        }

        if (config.boolCfg("zorka.diagnostics", true)) {
            createZorkaDiagMBean();
        }
    }


    private void initBshLibs() {

        ZorkaBshAgent bsh = getZorkaAgent();

        bsh.put("zorka", getZorkaLib());

        bsh.put("util", getUtilLib());

        if (config.boolCfg(SPY_PROP, SPY_DEFV)) {
            log.info("Enabling Zorka SPY");
            bsh.put("spy", getSpyLib());
            bsh.put("tracer", getTracerLib());
        }

        bsh.put("perfmon", getPerfMonLib());
        
        if (config.boolCfg(SYSLOG_PROP, SYSLOG_DEFV)) {
            log.info("Enabling Syslog subsystem ....");
            this.zorkaAgent.put("syslog", getSyslogLib());
        }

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


    private void warnExtensionsWithoutModules() {
        if (!config.listCfg(EXTENSIONS_PROP).isEmpty()) {
            log.warn("'{}' is set but '{}' is not: Extensions load only with Modules.", EXTENSIONS_PROP, MODULES_PROP);
        }
    }


    /**
     * @return Extensions of this agent (one manager for the life of the JVM)
     */
    public ExtensionManager getExtensionManager() {
        return extensionManager;
    }


    /**
     * @return Module side of the agent: registry mode, current Module Registry, listeners
     */
    public ModuleManager getModuleManager() {
        return moduleManager;
    }


    public synchronized QueryTranslator getTranslator() {
        if (translator == null) {
            String prefix = config.stringCfg(ZORKA_PREFIX_PROP, null);
            translator = new ZabbixQueryTranslator(prefix);
        }
        return translator;
    }


    public synchronized ZtxMatcherSet getTracerMatcherSet() {
        if (tracerMatcherSet == null) {

            File ztxDir = config.hasCfg(TRACER_TUNER_DIR_PROP)
                    ? new File(config.stringCfg(TRACER_TUNER_DIR_PROP, null))
                    : new File(config.getHomeDir(), TRACER_TUNER_DIR_DEFV);

            File ztxLog = config.hasCfg(TRACER_TUNER_XLOG_PROP)
                    ? new File(config.stringCfg(TRACER_TUNER_XLOG_PROP, null))
                    : new File(ztxDir, TRACER_TUNER_XLOG_DEFV);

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
            symbolRegistry = new SymbolRegistry();
        }
        return symbolRegistry;
    }


    private synchronized Executor getConnExecutor() {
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
                tracer = new LTracer(getTracerMatcherSet(), getSymbolRegistry(), getTracerTuner());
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
                getZorkaAgent(),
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
     * Returns reference to BSH agent.
     *
     * @return instance of Zorka BSH agent
     */
    public synchronized ZorkaBshAgent getZorkaAgent() {
        if (zorkaAgent == null) {
            long timeout = config.longCfg(ZORKA_REQ_TIMEOUT_PROP, ZORKA_REQ_TIMEOUT_DEFV);
            zorkaAgent = new ZorkaBshAgent(getConnExecutor(), getMainExecutor(), timeout, config);
        }
        return zorkaAgent;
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
     * @return dispatcher of Zabbix requests: Zabbix Keys first, BSH for what they do not know (until BSH is removed)
     */
    public synchronized ZabbixKeyDispatcher getZabbixKeyDispatcher() {
        if (zabbixKeyDispatcher == null) {
            long timeout = config.longCfg(ZORKA_REQ_TIMEOUT_PROP, ZORKA_REQ_TIMEOUT_DEFV);
            final QueryTranslator tr = getTranslator();
            final ZorkaBshAgent bsh = getZorkaAgent();
            ZabbixKeyDispatcher.Fallback fallback = new ZabbixKeyDispatcher.Fallback() {
                @Override
                public void exec(String request, ZorkaCallback callback) {
                    String expr;
                    try {
                        expr = tr.translate(request);
                    } catch (RuntimeException e) {
                        callback.handleError(e);
                        return;
                    }
                    if (expr != null) {
                        bsh.exec(expr, callback);
                    } else {
                        callback.handleResult(null);
                    }
                }
            };
            zabbixKeyDispatcher = new ZabbixKeyDispatcher(getZabbixKeyRegistry(),
                    config.stringCfg(ZORKA_PREFIX_PROP, null), getConnExecutor(), getMainExecutor(), timeout, fallback);
        }
        return zabbixKeyDispatcher;
    }

    public synchronized ZabbixActiveAgent getZabbixActiveAgent() {
        if (zabbixActiveAgent == null) {
            zabbixActiveAgent = new ZabbixActiveAgent(config, getZabbixKeyDispatcher(), getScheduledExecutor());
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
                    "zabbix", "127.0.0.1", 10055);
        }
        return zabbixAgentService;
    }


    public synchronized ZorkaLib getZorkaLib() {
        if (zorkaLib == null) {
            zorkaLib = new ZorkaLib(this, getTranslator());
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
                    getMainExecutor(), stats);
            httpService.start();
        }
        return httpService;
    }

    /**
     * Returns built-in HTTPS server. If zorka.http = no, will always return null.
     */
    public synchronized HttpService getHttpsService() {
        if (httpsService == null && config.boolCfg("zorka.https", false)) {
            httpsService = new HttpService("https",
                    config.mapCfg("zorka.https", "tls", "yes"),
                    getMainExecutor(), stats);
            httpsService.start();
        }
        return httpsService;
    }


    @Override
    public void shutdown() {

        log.info("Shutting down agent ...");

        // Before taking this monitor: Module constructors hold the registry lock and call synchronized getters.
        moduleManager.stop();

        synchronized (this) {
            shutdownServices();
        }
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

        if (httpService != null) {
            httpService.shutdown();
        }

        if (httpsService != null) {
            httpsService.shutdown();
        }
    }


    public void restart() {
        log.info("Reloading agent configuration...");
        config.reload();
        // TODO reconfigure logger here
        config.initLoggers();
        log.info("Agent configuration reloaded ...");

        if (config.boolCfg(ZABBIX_PROP, ZABBIX_DEFV)) {
            getZabbixAgentService().restart();
        }

        if (config.boolCfg(ZABBIX_ACTIVE_PROP, ZABBIX_ACTIVE_DEFV)) {
            getZabbixActiveAgent().restart();
        }
        
        getZorkaAgent().restart();
        initBshLibs();
        if (moduleManager.refreshMode()) {
            AgentDiagnostics.clear(AgentDiagnostics.CONFIG_ERRORS);
            extensionManager.reload();
            moduleManager.start();
        } else {
            warnExtensionsWithoutModules();
            getZorkaAgent().reloadScripts();
        }
        long l = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        log.info("Agent configuration scripts executed ({} errors).", l);
        log.info("Number of matchers in tracer configuration: {}", tracer.getMatcherSet().getMatchers().size());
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
            log.info("Error loading configuration scripts. ");
            getTracer().getMatcherSet().setPatternMatcherSet(oldSet);
        }

        ZorkaBshAgent bsh = getZorkaAgent();

        if (moduleManager.isEnabled()) {
            if (config.boolCfg(MODULES_AUTO_PROP, MODULES_AUTO_DVAL)) {
                Class[] allLoadedClasses = getRetransformer().getAllLoadedClasses();
                log.info("Probing for Module Triggers ({} classes to be probed).", allLoadedClasses.length);
                for (Class c : allLoadedClasses) {
                    moduleManager.probe(c.getName());
                }
            }
        } else if (getConfig().boolCfg("scripts.auto", false)) {
            // Check for scripts to load automatically
            if (log.isDebugEnabled()) {
                log.debug("Loaded scripts (before): {}", bsh.getLoadedScripts());
            }
            Class[] allLoadedClasses = getRetransformer().getAllLoadedClasses();
            log.info("Probing for BSH scripts ({} classes to be probed).", allLoadedClasses.length);
            bsh.probeSetup();
            for (Class c : allLoadedClasses) {
                if (log.isTraceEnabled()) {
                    log.trace("Probing class: {}", c.getName());
                }
                bsh.probe(c.getName());
            }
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
