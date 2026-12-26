/*
 * Copyright (c) 2012-2026 Rafał Lewczuk All Rights Reserved.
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

package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstaller;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.SpyClassLookup;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import com.jitlogic.zorka.core.test.spy.support.TestClass1;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.core.test.support.CoreTestUtil;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;

import static org.junit.Assert.*;

/** The start sequence: what is in place at each of its steps. */
public class AgentInstallerUnitTest extends ZorkaFixture {

    /** Tells the test that it is being created. */
    public static class RecordingModule extends AgentModule {
        public RecordingModule(ModuleContext ctx, Runnable created) {
            super(ctx);
            created.run();
        }
    }

    /** Has a Probe on a method of {@link TestClass1}. */
    public static class ProbeModule extends AgentModule {
        public ProbeModule(ModuleContext ctx, Consumer<String> event) {
            super(ctx);
            SpyProcessor probe = rec -> {
                event.accept("Probe");
                return rec;
            };
            ctx.spy().add(ctx.spy().instrument("undo")
                .include(ctx.spy().byMethod(TestClass1.class.getName(), "trivialMethod"))
                .onEnter(probe));
            ctx.onStop(() -> event.accept("stopped"));
        }
    }

    private final FakeInstrumentation jvm = new FakeInstrumentation();
    private final List<String> events = new ArrayList<String>();
    private final List<String> sink = new ArrayList<String>();
    private final MemoryTrapper trapper = new MemoryTrapper();
    private ZorkaTrapper oldTrapper;
    private SpyClassLookup oldLookup;
    private AgentInstance agent;

    @Before
    public void clearStatics() {
        // Not a MemoryTrapper itself: initLoggers() replaces that one when no log output is on.
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper::trap);
        trapper.drain(); // takes over what the replaced one held
        oldLookup = SpyClassLookup.INSTANCE;
        MainSubmitter.setSubmitter(null);
        MainSubmitter.setTracer(null);
        jvm.listener = this::event;
    }

    @After
    public void restoreStatics() {
        if (agent != null) {
            agent.shutdown();
        }
        SpyClassLookup.INSTANCE = oldLookup;
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private AgentInstance install(String spy, Consumer<AgentInstance> afterModules) {
        Properties props = new Properties();
        props.putAll(configProperties);
        props.setProperty("spy", spy);
        props.setProperty("modules", "rec");
        ModuleCatalog catalog = ModuleCatalog.of(ModuleCatalog.entry("rec", RecordingModule.class.getName(),
            ctx -> new RecordingModule(ctx, () -> event("Module"))));
        agent = AgentInstaller.install(jvm.instrumentation, new AgentConfig(props), Collections.singletonList(catalog),
            new TestSpyRetransformer(), sink::add, afterModules);
        return agent;
    }

    /** Records an event with what is in place at this moment. */
    private void event(String name) {
        StringBuilder sb = new StringBuilder(name).append(':');
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getMsg().startsWith("Starting ZORKA agent")) {
                sb.append(" loggers");
            }
        }
        if (mainSubmitterHas("submitter")) {
            sb.append(" submitter");
        }
        if (mainSubmitterHas("t")) {
            sb.append(" tracer");
        }
        if (!jvm.transformers.isEmpty()) {
            sb.append(" transformer");
        }
        events.add(sb.toString());
    }

    private static boolean mainSubmitterHas(String field) {
        try {
            Field f = MainSubmitter.class.getDeclaredField(field);
            f.setAccessible(true);
            return f.get(null) != null;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void theTransformerIsRegisteredWithEverythingItNeedsAndBeforeTheModules() {
        List<AgentInstance> given = new ArrayList<AgentInstance>();

        AgentInstance installed = install("yes", instance -> {
            given.add(instance);
            event("step");
        });

        assertEquals(Arrays.asList(
            "redefineModule: loggers",
            "redefineModule: loggers",
            "addTransformer: loggers submitter tracer transformer",
            "Module: loggers submitter tracer transformer",
            "step: loggers submitter tracer transformer"), events);
        assertEquals(Collections.singletonList(installed.getClassTransformer()), jvm.transformers);
        assertEquals(Collections.singletonList(installed), given);
        assertEquals(Arrays.asList("ZORKA: opened java.base/java.net to the agent",
            "ZORKA: opened java.net.http/jdk.internal.net.http to the agent"), sink);
    }

    /** The tracer is there all the same: AgentInstance sets it when it creates it. */
    @Test
    public void withoutSpyNothingIsInstrumentedButTheModulesAndTheStepRun() {
        install("no", instance -> event("step"));

        assertEquals(Arrays.asList("Module: loggers tracer", "step: loggers tracer"), events);
        assertEquals(Collections.emptyList(), sink);
    }

    @Test
    public void theStepMayBeMissing() {
        assertNotNull(install("yes", null).getModuleManager().registry().get("rec"));
    }

    @Test
    public void classesAreLookedUpInTheInstrumentation() {
        jvm.loaded.add(getClass());

        install("yes", null);

        assertSame(getClass(), SpyClassLookup.INSTANCE.findLoadedClass(null, getClass().getName()));
    }

    /** The failed start: the instance is known to the caller although install() returns none. */
    private void failedInstall(ModuleCatalog catalog, Consumer<AgentInstance> afterModules) {
        Properties props = new Properties();
        props.putAll(configProperties);
        props.setProperty("modules", "probe");
        props.setProperty("tracer", "yes"); // registers the exit hook
        try {
            AgentInstaller.install(jvm.instrumentation, new AgentConfig(props), Collections.singletonList(catalog),
                new TestSpyRetransformer(), sink::add, afterModules, created -> agent = created);
            fail("the exception did not reach the caller");
        } catch (IllegalStateException e) {
            assertEquals("boom", e.getMessage());
        }
    }

    @Test
    public void afterTheUndoNothingIsActiveAndWovenMethodsAreSilent() throws Exception {
        List<String> seen = new ArrayList<String>();
        Object[] woven = new Object[1];
        ModuleCatalog catalog = ModuleCatalog.of(ModuleCatalog.entry("probe", ProbeModule.class.getName(),
            ctx -> new ProbeModule(ctx, seen::add)));
        failedInstall(catalog, instance -> {
            instance.getTracerLib().include(instance.getSpyLib().byMethod(TestClass1.class.getName(),
                "~trivialMethod|errorMethod"));
            try {
                woven[0] = CoreTestUtil.instantiate(instance.getClassTransformer(), TestClass1.class.getName());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            throw new IllegalStateException("boom");
        });
        CoreTestUtil.invoke(woven[0], "trivialMethod");
        assertEquals("the method is not woven", Collections.singletonList("Probe"), seen);
        assertNotNull("no exit hook to remove", CoreTestUtil.getField(agent, "exitHook"));
        seen.clear();

        AgentInstaller.undo(jvm.instrumentation, agent);

        assertEquals(Collections.singletonList("stopped"), seen);
        assertEquals(Collections.emptyList(), jvm.transformers);
        assertFalse("submitter", mainSubmitterHas("submitter"));
        assertFalse("tracer", mainSubmitterHas("t"));
        assertNull("exit hook", CoreTestUtil.getField(agent, "exitHook"));

        trapper.drain();
        CoreTestUtil.invoke(woven[0], "trivialMethod");
        assertTrue(CoreTestUtil.invoke(woven[0], "errorMethod") instanceof NullPointerException);
        assertEquals("[]", trapper.getAll().toString());
        assertEquals("the Probe still runs", Collections.singletonList("stopped"), seen);
        agent = null; // shut down already
    }

    @Test
    public void anAgentThatFailedBeforeItHadATracerIsUndoneToo() {
        agent = new AgentInstance(new AgentConfig(configProperties), new TestSpyRetransformer());

        AgentInstaller.undo(jvm.instrumentation, agent);

        assertEquals(Collections.emptyList(), jvm.transformers);
        assertFalse("submitter", mainSubmitterHas("submitter"));
        assertFalse("tracer", mainSubmitterHas("t"));
        agent = null;
    }
}
