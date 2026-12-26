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


import com.jitlogic.zorka.common.ZorkaDrainable;
import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.*;
import com.jitlogic.zorka.core.integ.SyslogLib;
import com.jitlogic.zorka.core.integ.SyslogTrapper;
import org.slf4j.impl.ConsoleTrapper;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.*;
import java.util.function.UnaryOperator;

import static com.jitlogic.zorka.core.AgentConfigProps.*;

public class AgentConfig extends ZorkaConfig {

    private static final Logger log = LoggerFactory.getLogger(AgentConfig.class);

    /** Longest wait for a replaced log output to write what it was given. */
    private static final long LOG_DRAIN_MS = 2000;

    public final static String DEFAULT_CONF_PATH = "/com/jitlogic/zorka/core/zorka.properties";


    /** Names of the outputs that the application's side of the Embedded Agent may expect; equal to its service names. */
    public static final String EXPECTED_METRICS = "metrics";
    public static final String EXPECTED_SPANS = "spans";
    public static final String EXPECTED_TRACES = "traces";

    private String agentHome;

    /** Built from layers: there is no home directory and nothing to read again. */
    private boolean layered;

    /** What {@link #setEmbedded} has set; null until then. No property reads or changes them. */
    private Set<String> expected;
    private List<String> ownPaths;
    private List<String> tracerExclusions;

    public AgentConfig(String home) {
        this.agentHome = home;
        reload();
    }

    public AgentConfig(Properties props) {
        properties = props;
        homeDir = get(ZORKA_HOME_DIR_PROP);
        loadIncludes();
        setBaseProps();
    }

    /**
     * A configuration without a home directory: the bundled {@code zorka.properties}, then the layers in this order.
     * {@code include} is not read and {@code zorka.home.dir} is dropped.
     *
     * @param names Agent key to the name to show in messages; also asked for keys that are not set; never returns null
     */
    public AgentConfig(List<ConfigLayer> layers, UnaryOperator<String> names) {
        setNames(names);
        layered = true;
        loadLayers(null, null, DEFAULT_CONF_PATH, layers);
        setBaseProps();
    }

    /**
     * Sets what only the Embedded Agent knows, once, before the {@link AgentInstance} is created. It stays for the life of
     * this object, also over {@link #reload()}.
     *
     * @param expected         outputs that the application is going to register, by name
     * @param ownPaths         URI patterns of pages that no Probe reports, in the form of {@code http.trace.exclude}
     * @param tracerExclusions classes that the tracer never traces, in the form of {@code tracer.exclude}
     * @throws IllegalStateException when called again
     */
    public void setEmbedded(Set<String> expected, List<String> ownPaths, List<String> tracerExclusions) {
        if (this.expected != null) {
            throw new IllegalStateException("The settings of the Embedded Agent are set already");
        }
        this.expected = Collections.unmodifiableSet(new HashSet<>(expected));
        this.ownPaths = Collections.unmodifiableList(new ArrayList<>(ownPaths));
        this.tracerExclusions = Collections.unmodifiableList(new ArrayList<>(tracerExclusions));
    }

    /** @return whether the application is going to register this output; never in the Standalone Agent */
    public boolean expects(String output) {
        return expected != null && expected.contains(output);
    }

    /** @return URI patterns of the application's own pages; empty in the Standalone Agent */
    public List<String> getOwnPaths() {
        return ownPaths != null ? ownPaths : Collections.<String>emptyList();
    }

    /** @return classes that the tracer never traces, besides the usual ones; empty in the Standalone Agent */
    public List<String> getTracerExclusions() {
        return tracerExclusions != null ? tracerExclusions : Collections.<String>emptyList();
    }

    /**
     * Reloads configuration from the agent home. A configuration built from {@link Properties} (no agent home)
     * keeps its properties object and only reloads includes and base properties. A configuration built from layers
     * stays as it is: its settings are read once for the life of the JVM.
     */
    public void reload() {
        if (layered) {
            return;
        }
        if (agentHome != null) {
            loadLayers(agentHome, "zorka.properties", DEFAULT_CONF_PATH, Collections.<ConfigLayer>emptyList());
        }
        loadIncludes();
        setBaseProps();
    }

    private void loadIncludes() {
        for (String path : listCfg("include")) {
            loadCfg(properties, path, true);
        }
    }

    private void setBaseProps() {
        if (homeDir != null) {
            if (!properties.containsKey(ZORKA_LOG_DIR_PROP)) {
                properties.put(ZORKA_LOG_DIR_PROP, ZorkaUtil.path(homeDir, ZORKA_LOG_DIR_DVAL));
            }
        } else if (getLogDir() == null) {
            // Empty counts as not set: a path that refers to it must not become a path below /.
            properties.remove(ZORKA_LOG_DIR_PROP);
        }
    }

    /**
     * Adds and configures standard loggers.
     */
    public void initLoggers() {

        FileTrapper.ENABLE_FSYNC = boolCfg(ZORKA_LOG_FSYNC_PROP, ZORKA_LOG_FSYNC_DVAL);

        // An output that is on could not be set up (log directory, syslog address) and no other one took over: without
        // the console nobody would see the messages.
        boolean needsConsole = false;

        // The messages held before the start, for the outputs installed after the first one.
        List<MemoryTrapper.TrapperMessage> held = new ArrayList<>();

        ZorkaTrapper before = ZorkaLoggerFactory.getInstance().getTrapper();

        if (boolCfg(ZORKA_LOG_FILE_PROP, ZORKA_LOG_FILE_DVAL)) {
            needsConsole = !initFileTrapper(held);
        }

        // Not the result of initFileTrapper(): without a log directory it installs nothing and still returns true.
        boolean hasFile = ZorkaLoggerFactory.getInstance().getTrapper() != before;

        if (boolCfg(ZORKA_LOG_SYSLOG_PROP, ZORKA_LOG_SYSLOG_DVAL)) {
            needsConsole = !initSyslogTrapper(held) && !hasFile;
        }

        if (boolCfg(ZORKA_LOG_CONSOLE_PROP, ZORKA_LOG_CONSOLE_DVAL) || needsConsole) {
            initConsoleTrapper(held);
        }

        // No output took over from the trapper that holds the start messages: it would hold every message for good.
        // Before configure(), which throws on an invalid log level.
        if (ZorkaLoggerFactory.getInstance().getTrapper() instanceof MemoryTrapper) {
            ZorkaLoggerFactory.getInstance().swapTrapper((level, tag, msg, e, args) -> { });
        }

        // Finish main logger configuration
        ZorkaLoggerFactory.getInstance().configure(this.getProperties());


        log.info("Starting ZORKA agent {}", get("zorka.version"));
    }


    private void initConsoleTrapper(List<MemoryTrapper.TrapperMessage> held) {
        installTrapper(new ConsoleTrapper(), held);
    }

    /**
     * Installs a log output. Each output gets the messages held before the start: the first one from swapTrapper, a later
     * one from {@code held}. A replaced output writes what it was given before it is shut down.
     */
    private static void installTrapper(ZorkaTrapper trapper, List<MemoryTrapper.TrapperMessage> held) {
        ZorkaTrapper installed = ZorkaLoggerFactory.getInstance().getTrapper();
        if (installed instanceof MemoryTrapper) {
            held.addAll(((MemoryTrapper) installed).getAll());
        }
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        if (!(oldTrapper instanceof MemoryTrapper)) {
            for (MemoryTrapper.TrapperMessage m : held) {
                trapper.trap(m.getLogLevel(), m.getTag(), m.getMsg(), m.getE(), m.getArgs());
            }
        }
        // After the swap, so nothing new is queued behind the wait; outside swapTrapper, whose lock the output's thread needs.
        if (oldTrapper instanceof ZorkaDrainable) {
            ((ZorkaDrainable) oldTrapper).drain(LOG_DRAIN_MS);
        }
        if (oldTrapper instanceof ZorkaService) {
            ((ZorkaService) oldTrapper).shutdown();
        }
    }

    /** @return the syslog server to send to, or null after a counted error when the configured one cannot be used */
    private InetSocketAddress syslogServer() {
        String server = stringCfg(ZORKA_LOG_SYSLOG_ADDR_PROP, ZORKA_LOG_SYSLOG_ADDR_DVAL);
        String reason;
        try {
            InetSocketAddress address = SyslogTrapper.resolve(server);
            if (address.getPort() != 0) {
                return address;
            }
            reason = "the port is out of range"; // every send to port 0 fails
        } catch (UnknownHostException e) {
            reason = "the name does not resolve";
        } catch (IllegalArgumentException e) {
            reason = e.getMessage();
        }
        markError("Cannot use " + nameOf(ZORKA_LOG_SYSLOG_ADDR_PROP) + " = '" + server + "': " + reason
                + ". There is no syslog output.", null);
        return null;
    }

    /**
     * Creates and configures syslogt trapper according to configuration properties
     *
     * @return false when it could not be created
     */
    private boolean initSyslogTrapper(List<MemoryTrapper.TrapperMessage> held) {
        try {
            InetSocketAddress server = syslogServer();
            if (server == null) {
                return false;
            }
            String hostname = stringCfg(ZORKA_HOSTNAME_PROP, ZORKA_HOSTNAME_DVAL);
            int syslogFacility = SyslogLib.getFacility(stringCfg(ZORKA_LOG_SYSLOG_FACILITY_PROP, ZORKA_LOG_SYSLOG_FACILITY_DVAL));

            SyslogTrapper trapper = new SyslogTrapper(server, hostname, syslogFacility);
            trapper.disableTrapCounter();
            trapper.start();

            installTrapper(trapper, held);
            return true;
        } catch (Exception e) {
            log.error("Error parsing logger arguments", e);
            log.info("Syslog trapper will be disabled.");
            AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
            return false;
        }

    }


    /**
     * Creates and configures file trapper according to configuration properties
     *
     * @return false when the log directory, given without a home directory, cannot be written to
     */
    private boolean initFileTrapper(List<MemoryTrapper.TrapperMessage> held) {
        String logDir = getLogDir();
        if (logDir == null) {
            missingDir(ZORKA_LOG_FILE_PROP, ZORKA_LOG_DIR_PROP);
            return true;
        }
        boolean logExceptions = boolCfg("zorka.log.exceptions", true);
        String logFileName = stringCfg(ZORKA_LOG_FILE_NAME_PROP, ZORKA_LOG_FILE_NAME_DVAL);
        ZorkaLogLevel logThreshold = ZorkaLogLevel.DEBUG;

        int maxSize = 4 * 1024 * 1024, maxLogs = 4; // TODO int -> long

        try {
            logThreshold = ZorkaLogLevel.valueOf(stringCfg(ZORKA_LOG_LEVEL_PROP, ZORKA_LOG_LEVEL_DVAL));
            maxSize = (int) (long) kiloCfg(ZORKA_LOG_FILE_SIZE_PROP, ZORKA_LOG_FILE_SIZE_DVAL);
            maxLogs = intCfg(ZORKA_LOG_FILE_NUM_PROP, ZORKA_LOG_FILE_NUM_DVAL);
        } catch (Exception e) {
            log.error("Error parsing logger arguments", e);
            log.info("File trapper will be disabled.");
            AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
        }


        File logFile = new File(logDir, logFileName);
        if (!makeLogParentDirs(logFile)) {
            markError("Cannot write to the log directory '" + logFile.getParent() + "' ("
                    + nameOf(ZORKA_LOG_DIR_PROP) + "): there is no log file.", null);
            return false;
        }
        FileTrapper trapper = FileTrapper.rolling(logThreshold, logFile.getPath(), maxLogs, maxSize, logExceptions);
        trapper.disableTrapCounter();
        trapper.start();

        installTrapper(trapper, held);
        return true;
    }

    @Override
    protected void markError(String msg, Throwable e) {
        super.markError(msg, e);
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
    }
}
