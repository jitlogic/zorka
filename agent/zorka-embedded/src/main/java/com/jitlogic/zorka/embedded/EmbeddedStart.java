/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.common.util.AgentResources;
import com.jitlogic.zorka.common.util.AgentThreadFactory;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentConfigProps;
import com.jitlogic.zorka.core.AgentInstaller;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.TraceOutputs;
import com.jitlogic.zorka.core.bridge.SpanControl;
import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.agent.MetricsModule;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/**
 * The start behind the guard of {@link EmbeddedAgent}, which touches this class only after the guard has passed: next to
 * a Standalone Agent the common classes would come from the jar of that one.
 */
final class EmbeddedStart {

    private static volatile AgentInstance agent;

    private EmbeddedStart() {
    }

    /** @return the running Agent, null unless a start succeeded */
    static AgentInstance agent() {
        return agent;
    }

    /**
     * @param begin {@code System.nanoTime()} at the beginning of the start
     * @return null when the Agent runs, else the reason in one line, which is printed. When undoing or printing fails
     *         too, the exception of the start is thrown instead, with the later one as a suppressed exception.
     */
    static String run(Instrumentation instrumentation, Map<String, Object> request, long begin) {
        AtomicReference<AgentInstance> created = new AtomicReference<AgentInstance>();
        try {
            ServiceRegistry services = new ServiceRegistry();
            AgentInstance started = install(instrumentation, request, services, created::set);
            Messages.print(ZorkaLogLevel.INFO, startLine(started, (System.nanoTime() - begin) / 1000000L), null);
            Bridge.open(services);
            agent = started;
            return null;
        } catch (Throwable e) {
            try {
                return failed(instrumentation, created.get(), e);
            } catch (Throwable next) {
                if (next != e) {
                    e.addSuppressed(next);
                }
                throw e;
            }
        }
    }

    /** Leaves nothing active, prints the message and returns the reason. {@code created} is null without an Agent yet. */
    private static String failed(Instrumentation instrumentation, AgentInstance created, Throwable e) {
        if (created != null) {
            AgentInstaller.undo(instrumentation, created);
        }
        AgentThreadFactory.constructDirectly();
        String reason = ThrowableUtil.text(e).replaceAll("[\\r\\n]+", " ");
        Messages.print(ZorkaLogLevel.ERROR,
                "Zorka did not start: " + reason + ". The application runs without Zorka.", e);
        return reason;
    }

    /** @param services gets what the Agent offers and takes; the caller publishes it when the start has succeeded */
    private static AgentInstance install(Instrumentation instrumentation, Map<String, Object> request,
                                         ServiceRegistry services, Consumer<AgentInstance> created) {
        AgentResources.setSource(resources((JarFile) request.get(EmbeddedAgent.RESOURCES)));
        // before anything constructs a thread
        AgentThreadFactory.useConstructingThread();

        EmbeddedConfig embedded = EmbeddedConfig.from(request);
        for (String message : embedded.messages()) {
            Messages.print(ZorkaLogLevel.WARN, message, null);
        }
        AgentConfig config = embedded.config();
        // Until the installer sets the outputs the log is collected, at INFO, and then printed whatever the level is.
        ZorkaLoggerFactory.getInstance().configure(config.getProperties());

        // Here: what the installer needs already, made from the configuration (trace transport).

        // not a static field: a failure of slf4j is then a failed start like any other
        Logger log = LoggerFactory.getLogger(EmbeddedStart.class);
        RealSpyRetransformer real = new RealSpyRetransformer(instrumentation, config);
        DeferredRetransformer deferred = new DeferredRetransformer(real);
        AgentInstance started = AgentInstaller.install(instrumentation, config,
                Collections.singletonList(BuiltinModules.catalog()), deferred, log::debug,
                new LoadedClasses(instrumentation, real, deferred, System::nanoTime), created);

        // Here: what needs the running Agent.
        services.offer(Bridge.METRICS, started.getMetricSubscriptions()::subscribe);
        SpanService.addTo(services, SpanControl.NONE);

        return started;
    }

    /** Reads the open jar: the Runtime is only on the bootstrap search, where a class finds no resources of its jar. */
    private static Function<String, InputStream> resources(JarFile runtime) {
        if (runtime == null) {
            throw new IllegalArgumentException("The start request has no " + EmbeddedAgent.RESOURCES);
        }
        return path -> {
            ZipEntry entry = runtime.getEntry(path.startsWith("/") ? path.substring(1) : path);
            try {
                return entry != null ? runtime.getInputStream(entry) : null;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private static String startLine(AgentInstance started, long millis) {
        return "Zorka " + started.getConfig().stringCfg("zorka.version", "unknown") + " started in " + millis + " ms."
                + " Traces to: " + joined(traceOutputs(started)) + ". Metrics to: " + joined(metricOutputs(started)) + ".";
    }

    private static String joined(List<String> names) {
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    /**
     * @return the outputs that {@link TracerModule} has created, then, while the tracer is on, those that need no output
     *         of it. A Module that does not exist yet has created none, but a Module Trigger may create it later, so the
     *         others are named; not after its failure.
     */
    private static List<String> traceOutputs(AgentInstance started) {
        TracerModule module = started.getModuleManager().registry().get(TracerModule.class);
        List<String> names = module != null ? new ArrayList<String>(module.outputNames()) : new ArrayList<String>();
        AgentConfig config = started.getConfig();
        if (config.boolCfg(AgentConfigProps.TRACER_PROP, AgentConfigProps.TRACER_DEFV) && !tracerFailed(started)) {
            if (config.expects(AgentConfig.EXPECTED_SPANS)) {
                names.add("Micrometer Tracing");
            }
            if (config.expects(AgentConfig.EXPECTED_TRACES)) {
                names.add("Embedded zico");
            }
            if (TraceOutputs.tuner(config)) {
                names.add("tuner " + config.stringCfg(AgentConfigProps.TRACER_TUNER_DIR_PROP, null));
            }
        }
        return names;
    }

    /**
     * @return the native outputs that {@link MetricsModule} has created, then Micrometer when metrics are expected. It
     *         does not need that Module, which may be missing, have failed or be off ({@code metrics}): the Modules with
     *         Probes count without it. Not after a failure of {@code tracer}, see {@link #tracerFailed}.
     */
    private static List<String> metricOutputs(AgentInstance started) {
        MetricsModule module = started.getModuleManager().registry().get(MetricsModule.class);
        List<String> names = module != null ? new ArrayList<String>(module.outputNames()) : new ArrayList<String>();
        if (started.getConfig().expects(AgentConfig.EXPECTED_METRICS) && !tracerFailed(started)) {
            names.add("Micrometer");
        }
        return names;
    }

    /**
     * Most Modules with Probes, and {@code metrics} with the JVM metrics, require {@code tracer}: after its failure they
     * fail too. So the start line then names no expected output, although a few Modules that do not require it, such as
     * {@code logging}, still count.
     */
    private static boolean tracerFailed(AgentInstance started) {
        return started.getModuleManager().registry().failedIds().contains("tracer");
    }
}
