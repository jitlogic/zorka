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

import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.spy.ClassRetransformer;
import com.jitlogic.zorka.core.spy.OriginalClassFiles;
import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcherSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The step after the Modules: instruments what was loaded before the start. It replays the Module Triggers, then
 * retransforms the classes with a Probe, the main class and the application's own classes, in this order, for a limited
 * time and then in the background, and opens the {@link DeferredRetransformer}. Keeps no reference to a class: that would hold the application's class loader.
 */
final class LoadedClasses implements Consumer<AgentInstance> {

    private static final Logger log = LoggerFactory.getLogger(LoadedClasses.class);

    /** Classes per call of the JVM. */
    private static final int BLOCK = 250;

    /** For selecting and retransforming on the thread of the start; what is left then goes to the background. */
    private static final long BUDGET_NANOS = 500_000_000L;

    private final Instrumentation instrumentation;
    private final RealSpyRetransformer real;
    private final DeferredRetransformer deferred;
    private final LongSupplier nanos;
    private final ClassRetransformer retransformer;

    /**
     * @param real  the one behind {@code deferred}
     * @param nanos the clock, as {@code System.nanoTime()}
     */
    LoadedClasses(Instrumentation instrumentation, RealSpyRetransformer real, DeferredRetransformer deferred,
                  LongSupplier nanos) {
        this.instrumentation = instrumentation;
        this.real = real;
        this.deferred = deferred;
        this.nanos = nanos;
        this.retransformer = new ClassRetransformer(instrumentation, log);
    }

    @Override
    public void accept(AgentInstance agent) {
        run(agent, LoadedClasses::stackOfMain);
    }

    /** @return the stack of the live thread {@code main}, empty without one */
    private static StackTraceElement[] stackOfMain() {
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            if ("main".equals(e.getKey().getName())) {
                return e.getValue();
            }
        }
        return new StackTraceElement[0];
    }

    /**
     * A failure of the pass is logged and does not reach the caller.
     *
     * @param stackOfMain gives the stack of the application's main thread, the top frame first
     */
    void run(AgentInstance agent, Supplier<StackTraceElement[]> stackOfMain) {
        // given back when the pass fails: nothing else would weave their classes
        List<DeferredRetransformer.Request> definitions = Collections.emptyList();
        try {
            if (agent.getConfig().boolCfg("spy", true)) {
                long begin = nanos.getAsLong();
                agent.getModuleManager().replayTriggers(instrumentation.getAllLoadedClasses());
                long replayed = nanos.getAsLong();
                // In this order: a class loaded later sees the definitions while it loads.
                definitions = deferred.takeDefinitions();
                Set<SpyMatcherSet> matchers = matchers(definitions, agent.getClassTransformer().getSdefs());
                Pass pass = select(instrumentation.getAllLoadedClasses(), matchers, mainClassName(stackOfMain.get()),
                        agent.getClassTransformer().getOriginalClassFiles());
                long selected = nanos.getAsLong();
                pass.run(() -> nanos.getAsLong() - replayed >= BUDGET_NANOS);
                log.debug("pass: replay={} select={} retransform={} probes={} own={} blocks={} left={} refused={}",
                        millis(replayed - begin), millis(selected - replayed), millis(nanos.getAsLong() - selected),
                        pass.probes, pass.own.size(), pass.blocks, pass.left(), pass.refused);
                if (pass.left() > 0) {
                    real.runInBackground(() -> finish(pass)); // before open(): nothing collected comes first
                }
                definitions = Collections.emptyList();
            }
        } catch (Throwable e) {
            log.error("Error instrumenting the classes loaded before the start.", e);
        } finally {
            deferred.open(definitions);
        }
    }

    /** The rest of the pass, in the background. */
    private void finish(Pass pass) {
        try {
            long begin = nanos.getAsLong();
            pass.run(() -> false);
            log.debug("rest of the pass: retransform={} blocks={} refused={}", millis(nanos.getAsLong() - begin),
                    pass.blocks, pass.refused);
        } finally {
            pass.clear();
        }
    }

    private static long millis(long nanos) {
        return nanos / 1_000_000L;
    }

    /**
     * Those of the requests too: the classes of a removed or replaced definition may be woven already and match no
     * current one.
     *
     * @return a set by identity: a definition and its request share one object
     */
    private static Set<SpyMatcherSet> matchers(List<DeferredRetransformer.Request> requests, Set<SpyDefinition> sdefs) {
        Set<SpyMatcherSet> matchers = Collections.newSetFromMap(new IdentityHashMap<SpyMatcherSet, Boolean>());
        for (SpyDefinition sdef : sdefs) {
            matchers.add(sdef.getMatcherSet());
        }
        for (DeferredRetransformer.Request request : requests) {
            matchers.add(request.newSet);
            if (request.oldSet != null) {
                matchers.add(request.oldSet);
            }
        }
        return matchers;
    }

    /** @return class of the topmost frame of a method {@code main}: below may be that of a launcher; null without one */
    private static String mainClassName(StackTraceElement[] stack) {
        for (StackTraceElement frame : stack) {
            if ("main".equals(frame.getMethodName())) {
                return frame.getClassName();
            }
        }
        return null;
    }

    private Pass select(Class<?>[] loaded, Set<SpyMatcherSet> matchers, String mainClass,
                        OriginalClassFiles originalClassFiles) {
        Set<String> locations = new HashSet<String>();
        for (Class<?> c : loaded) {
            if (c.getName().equals(mainClass)) {
                String location = location(codeSource(c));
                if (location != null) {
                    locations.add(location);
                }
            }
        }

        if (locations.isEmpty()) {
            log.debug("No main class found ({}): only classes with a Probe are retransformed.", mainClass);
        }

        List<Class<?>> probed = new ArrayList<Class<?>>();
        List<Class<?>> main = new ArrayList<Class<?>>();
        List<Class<?>> others = new ArrayList<Class<?>>();
        Set<Class<?>> own = new HashSet<Class<?>>();
        // by identity: hashCode and equals of a CodeSource are those of its URL, which may ask DNS
        Map<CodeSource, Boolean> ownSources = new IdentityHashMap<CodeSource, Boolean>();
        for (Class<?> c : loaded) {
            if (c.isInterface()) {
                continue;
            }
            CodeSource source = locations.isEmpty() ? null : codeSource(c);
            boolean isOwn = source != null
                    && ownSources.computeIfAbsent(source, s -> locations.contains(location(s)));
            boolean isProbed = matches(c, matchers);
            if ((isOwn || isProbed) && retransformer.canRetransform(c)) {
                (isProbed ? probed : c.getName().equals(mainClass) ? main : others).add(c);
                if (isOwn) {
                    own.add(c);
                }
            }
        }
        List<Class<?>> classes = new ArrayList<Class<?>>(probed);
        classes.addAll(main);
        classes.addAll(others);
        return new Pass(classes, own, probed.size(), originalClassFiles);
    }

    private static boolean matches(Class<?> clazz, Set<SpyMatcherSet> matchers) {
        for (SpyMatcherSet matcher : matchers) {
            if (matcher.classMatch(clazz, false)) {
                return true;
            }
        }
        return false;
    }

    /** @return null for a class without one and for those of the bootstrap loader */
    private static CodeSource codeSource(Class<?> clazz) {
        return clazz.getClassLoader() != null ? clazz.getProtectionDomain().getCodeSource() : null;
    }

    private static String location(CodeSource source) {
        URL location = source != null ? source.getLocation() : null;
        return location != null ? location.toString() : null;
    }

    /** The selected classes and how far they are done. */
    private final class Pass {

        private final List<Class<?>> classes;
        /** The application's own classes among them. */
        private final Set<Class<?>> own;
        private final int probes;
        private final OriginalClassFiles originalClassFiles;
        /** Index of the first class not done yet. */
        private int next;
        /** Blocks done and classes refused by the last {@link #run}. */
        private int blocks, refused;

        Pass(List<Class<?>> classes, Set<Class<?>> own, int probes, OriginalClassFiles originalClassFiles) {
            this.classes = classes;
            this.own = own;
            this.probes = probes;
            this.originalClassFiles = originalClassFiles;
        }

        int left() {
            return classes.size() - next;
        }

        /** @param stop asked after each block */
        void run(BooleanSupplier stop) {
            blocks = 0;
            refused = 0;
            while (left() > 0) {
                List<Class<?>> block = classes.subList(next, Math.min(next + BLOCK, classes.size()));
                for (Class<?> c : block) {
                    if (own.contains(c)) {
                        originalClassFiles.remember(c); // the first retransformation needs it already
                    }
                }
                refused += retransformer.retransform(block, BLOCK, 0, Level.DEBUG);
                next += block.size();
                blocks++;
                if (stop.getAsBoolean()) {
                    break;
                }
            }
        }

        void clear() {
            classes.clear();
            own.clear();
        }
    }
}
