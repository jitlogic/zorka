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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;
import org.slf4j.spi.LocationAwareLogger;

import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** The pass over classes from before the start, in a JVM and with a clock that the test drives. */
public class LoadedClassesUnitTest extends ZorkaFixture {

    private static final String APP = "file:/app/classes/";
    private static final String LIB = "file:/app/lib.jar";

    private static final SpyProcessor PROBE = rec -> rec;

    /** The Module that the replay creates. */
    public static class TriggeredModule extends AgentModule {
        public TriggeredModule(ModuleContext ctx) {
            super(ctx);
            ctx.spy().add(ctx.spy().instrument("triggered").include(ctx.spy().byMethod("lib.Hooked", "call"))
                    .onEnter(PROBE));
        }
    }

    /**
     * Defines empty classes, each with a code source object of its own. Has no class files, but notes
     * which were asked for.
     */
    private final class Loader extends ClassLoader {
        Class<?> define(String name, String location, int access) {
            ClassWriter cw = new ClassWriter(0);
            cw.visit(Opcodes.V1_8, access, name.replace('.', '/'), null, "java/lang/Object", null);
            cw.visitEnd();
            byte[] b = cw.toByteArray();
            try {
                CodeSource source = new CodeSource(location != null ? new URL(location) : null, (Certificate[]) null);
                return defineClass(name, b, 0, b.length, new ProtectionDomain(source, null));
            } catch (MalformedURLException e) {
                throw new IllegalArgumentException(e);
            }
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            read.add(jvm.retransformCalls.size() + " " + name);
            return null;
        }
    }

    /** The class files asked for, each with the number of the calls of {@code retransformClasses} until then. */
    private final List<String> read = new CopyOnWriteArrayList<String>();

    private final FakeInstrumentation jvm = new FakeInstrumentation();
    private final Loader loader = new Loader();
    private RealSpyRetransformer real;
    private DeferredRetransformer deferred;
    private AgentInstance agent;

    /** Time on the clock after so many calls of {@code retransformClasses}, in milliseconds; the last one stays. */
    private long[] clock = {0};

    private final MemoryTrapper trapper = new MemoryTrapper();
    private ZorkaTrapper oldTrapper;
    private int oldLevel;

    private static ZorkaTrapperLogger logger() {
        return (ZorkaTrapperLogger) LoggerFactory.getLogger(LoadedClasses.class);
    }

    @Before
    public void swapTrapper() {
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // takes over what the replaced one held
        oldLevel = logger().getLogLevel();
        logger().setLogLevel(LocationAwareLogger.DEBUG_INT);
    }

    @After
    public void restoreTrapper() {
        logger().setLogLevel(oldLevel);
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    /** @return level and text of the lines of the class under test */
    private List<String> logged() {
        List<String> ret = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if ("LoadedClasses".equals(m.getTag())) {
                ret.add(m.getLogLevel() + " " + m.getMsg());
            }
        }
        return ret;
    }

    @Before
    public void createAgent() {
        createAgent("yes");
    }

    private void createAgent(String spy) {
        Properties props = new Properties();
        props.putAll(configProperties);
        props.setProperty("spy", spy);
        AgentConfig config = new AgentConfig(props);
        real = new RealSpyRetransformer(jvm.instrumentation, config);
        deferred = new DeferredRetransformer(real);
        agent = new AgentInstance(config, deferred, Collections.singletonList(ModuleCatalog.of(ModuleCatalog.entry(
                "triggered", TriggeredModule.class.getName(), TriggeredModule::new, "lib.Hooked"))));
        agent.getClassTransformer(); // as the installer does
    }

    @After
    public void stopAgent() {
        agent.shutdown();
    }

    /** Defines a class that is loaded before the start. */
    private Class<?> loaded(String name, String location) {
        return loaded(loader, name, location, Opcodes.ACC_PUBLIC);
    }

    private Class<?> loaded(Loader loader, String name, String location, int access) {
        Class<?> c = loader.define(name, location, access);
        jvm.loaded.add(c);
        return c;
    }

    private SpyDefinition definition(String name, String... classNames) {
        SpyLib spy = agent.getSpyLib();
        SpyDefinition def = spy.instrument(name).onEnter(PROBE);
        for (String className : classNames) {
            def = def.include(spy.byMethod(className, "call"));
        }
        return def;
    }

    private static StackTraceElement frame(String className, String method) {
        return new StackTraceElement(className, method, null, -1);
    }

    /** The step, for a main thread with these frames, the top one first. */
    private void run(StackTraceElement... stack) {
        step().run(agent, () -> stack);
    }

    private LoadedClasses step() {
        return new LoadedClasses(jvm.instrumentation, real, deferred,
                () -> 7_000_000L + 1_000_000L * clock[Math.min(jvm.retransformCalls.size(), clock.length - 1)]);
    }

    /** Defines the main class and other own classes, {@code count} in all. @return them in the order of the pass */
    private List<Class<?>> loadedApplication(int count) {
        List<Class<?>> classes = new ArrayList<Class<?>>();
        classes.add(loaded("app.Main", APP));
        for (int i = 1; i < count; i++) {
            classes.add(loaded("app.C" + i, APP));
        }
        return classes;
    }

    /** Keeps the background from beginning anything until the latch is counted down. */
    private CountDownLatch holdBackground() {
        CountDownLatch gate = new CountDownLatch(1);
        real.runInBackground(() -> {
            try {
                gate.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        return gate;
    }

    private void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            CountDownLatch done = new CountDownLatch(1);
            real.runInBackground(done::countDown);
            assertTrue("the background is not done", done.await(30, TimeUnit.SECONDS));
        }
    }

    private void assertRetransformed(Class<?>... expected) {
        List<String> names = new ArrayList<String>();
        for (Class<?> c : expected) {
            names.add(c.getName());
        }
        assertEquals(names, new ArrayList<String>(jvm.retransformed));
    }

    @Test
    public void classesWithAProbeComeFirstThenTheMainClassThenTheOtherOwnOnes() throws Exception {
        Class<?> own1 = loaded("app.Own1", APP);
        Class<?> probed1 = loaded("lib.Probed1", LIB);
        loaded("lib.Other", LIB);
        Class<?> main = loaded("app.Main", APP);
        Class<?> own2 = loaded("app.Own2", APP);
        Class<?> probed2 = loaded("lib.Probed2", LIB);
        agent.getSpyLib().add(definition("a", "lib.Probed2"), definition("b", "lib.Probed1", "lib.Probed2"));

        run(frame("app.Main", "main"));

        assertRetransformed(probed1, probed2, main, own1, own2);
        settle();
        assertRetransformed(probed1, probed2, main, own1, own2);
    }

    @Test
    public void anOwnClassWithAProbeIsDoneOnceWithTheFirstGroup() throws Exception {
        Class<?> own1 = loaded("app.Own1", APP);
        Class<?> main = loaded("app.Main", APP);
        Class<?> own2 = loaded("app.Own2", APP);
        agent.getSpyLib().add(definition("a", "app.Main", "app.Own2"));

        run(frame("app.Main", "main"));

        settle();
        assertRetransformed(main, own2, own1);
    }

    @Test
    public void interfacesAndClassesTheJvmCannotChangeAreLeftOut() {
        int itf = Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT;
        loaded(loader, "lib.ProbedItf", LIB, itf);
        jvm.unmodifiable.add(loaded("lib.ProbedFixed", LIB));
        loaded(loader, "app.Main", APP, itf); // its main method counts all the same
        jvm.unmodifiable.add(loaded("app.Fixed", APP));
        Class<?> own = loaded("app.Own", APP);
        jvm.loaded.add(String[].class);
        agent.getSpyLib().add(definition("a", "lib.ProbedItf", "lib.ProbedFixed"));

        run(frame("app.Main", "main"));

        assertRetransformed(own);
    }

    @Test
    public void theMainClassIsThatOfTheTopmostMainFrame() {
        loaded("boot.Launcher", LIB);
        Class<?> main = loaded("app.Main", APP);

        run(frame("java.util.concurrent.FutureTask", "get"), frame("app.Main", "run"), frame("app.Main", "main"),
                frame("boot.Launcher", "launch"), frame("boot.Launcher", "main"));

        assertRetransformed(main);
    }

    /** As with DevTools. */
    @Test
    public void everyLoadedClassOfThatNameIsAMainClass() {
        Loader restart = new Loader();
        Class<?> own = loaded("app.Own", APP);
        Class<?> main = loaded("app.Main", APP);
        Class<?> restarted = loaded(restart, "app.Main", "file:/restart/", Opcodes.ACC_PUBLIC);
        Class<?> restartedOwn = loaded(restart, "app.Own", "file:/restart/", Opcodes.ACC_PUBLIC);

        run(frame("app.Main", "main"));

        assertEquals(Collections.singletonList(Arrays.asList(main, restarted, own, restartedOwn)), jvm.retransformCalls);
    }

    @Test
    public void withoutAMainClassTheClassesWithAProbeAreStillDone() {
        Class<?> probed = loaded("lib.Probed", LIB);
        loaded("app.Own", APP);
        loaded("app.NoLocation", null);
        jvm.loaded.add(Integer.class); // no class loader
        agent.getSpyLib().add(definition("a", "lib.Probed"));

        for (StackTraceElement[] stack : new StackTraceElement[][] {{}, {frame("app.Own", "run")},
                {frame("app.NotLoaded", "main")}, {frame("app.NoLocation", "main")},
                {frame("java.lang.Integer", "main")}}) {
            jvm.retransformed.clear();
            deferred = new DeferredRetransformer(real);

            run(stack);

            assertRetransformed(probed);
        }
    }

    @Test
    public void theReplayCreatesTheModulesOfLoadedClasses() throws Exception {
        agent.start();
        Class<?> hooked = loaded("lib.Hooked", LIB);

        run();

        settle();
        assertRetransformed(hooked);
    }

    /** They may be woven already. */
    @Test
    public void classesOfRemovedAndReplacedDefinitionsAreDoneToo() throws Exception {
        Class<?> removed = loaded("lib.Removed", LIB);
        Class<?> before = loaded("lib.Before", LIB);
        Class<?> after = loaded("lib.After", LIB);
        agent.getSpyLib().add(definition("a", "lib.Removed"), definition("b", "lib.Before"));
        agent.getClassTransformer().remove("a");
        agent.getSpyLib().add(definition("b", "lib.After"));

        run();

        settle();
        assertRetransformed(removed, before, after);
    }

    @Test
    public void aDefinitionRemovedBeforeThePassIsNoLongerWoven() {
        jvm.loaded.add(TriggeredModule.class);
        jvm.loaded.add(LoadedClassesUnitTest.class);
        jvm.transformer = agent.getClassTransformer();
        SpyLib spy = agent.getSpyLib();
        spy.add(spy.instrument("gone").include(spy.byMethod(TriggeredModule.class.getName(), "<init>"))
                .onEnter(PROBE));
        spy.add(spy.instrument("kept").include(spy.byMethod(LoadedClassesUnitTest.class.getName(), "stopAgent"))
                .onEnter(PROBE));
        agent.getClassTransformer().remove("gone");

        run();

        assertRetransformed(TriggeredModule.class, LoadedClassesUnitTest.class);
        assertEquals("kept", agent.getClassTransformer().getContext(1).getSpyDefinition().getName());
        assertNull(agent.getClassTransformer().getContext(2));
    }

    @Test
    public void requestsNotByDefinitionAndThoseMadeDuringThePassAreCarriedOutAfterIt() throws Exception {
        Class<?> own = loaded("app.Main", APP);
        Class<?> late = loaded("lib.Late", LIB);
        Class<?> named = loaded("lib.Named", LIB);
        deferred.retransform(new HashSet<String>(Collections.singleton("lib.Named")));
        // the scan of the replay, then that of the pass: the definitions have been read
        jvm.onNextScan = () -> jvm.onNextScan = () -> agent.getSpyLib().add(definition("late", "lib.Late"));

        run(frame("app.Main", "main"));

        settle();
        assertRetransformed(own, named, late);
    }

    @Test
    public void from500msOnTheRestIsDoneInTheBackgroundInTheSameBlocks() throws Exception {
        List<Class<?>> classes = loadedApplication(801);
        jvm.refused.add(classes.get(600));
        clock = new long[] {0, 499, 500};
        CountDownLatch gate = holdBackground();

        run(frame("app.Main", "main"));

        assertEquals(Arrays.asList(classes.subList(0, 250), classes.subList(250, 500)), jvm.retransformCalls);
        assertEquals(Collections.singletonList(
                "DEBUG pass: replay=0 select=0 retransform=500 probes=0 own=801 blocks=2 left=301 refused=0"), logged());

        gate.countDown();
        settle();
        assertEquals("the block after", classes.subList(500, 750), jvm.retransformCalls.get(2));
        assertEquals("the last one", classes.subList(750, 801), jvm.retransformCalls.get(jvm.retransformCalls.size() - 1));
        List<String> names = new ArrayList<String>();
        classes.forEach(c -> names.add(c.getName()));
        names.remove(600);
        assertEquals(names, new ArrayList<String>(jvm.retransformed));
        assertEquals("DEBUG rest of the pass: retransform=0 blocks=2 refused=1", logged().get(logged().size() - 1));
    }

    @Test
    public void before500msNothingIsLeftForTheBackground() throws Exception {
        List<Class<?>> classes = loadedApplication(600);
        clock = new long[] {0, 100, 499};
        CountDownLatch gate = holdBackground();

        run(frame("app.Main", "main"));

        assertEquals(Arrays.asList(classes.subList(0, 250), classes.subList(250, 500), classes.subList(500, 600)),
                jvm.retransformCalls);
        gate.countDown();
        settle();
        assertEquals(Collections.singletonList(
                "DEBUG pass: replay=0 select=0 retransform=499 probes=0 own=600 blocks=3 left=0 refused=0"), logged());
    }

    @Test
    public void aLateLastBlockLeavesNothingEither() throws Exception {
        loadedApplication(250);
        clock = new long[] {0, 9000};

        run(frame("app.Main", "main"));

        settle();
        assertEquals(Collections.singletonList(
                "DEBUG pass: replay=0 select=0 retransform=9000 probes=0 own=250 blocks=1 left=0 refused=0"), logged());
    }

    /** The replay does not count, selecting does. */
    @Test
    public void theClockStartsAfterTheReplay() {
        loadedApplication(600);
        jvm.onNextScan = () -> {
            clock = new long[] {2000};
            jvm.onNextScan = () -> clock = new long[] {2300, 2400, 2500};
        };

        run(frame("app.Main", "main"));

        assertEquals("DEBUG pass: replay=2000 select=300 retransform=200 probes=0 own=600 blocks=2 left=100 refused=0",
                logged().get(0));
    }

    @Test
    public void theRestOfThePassComesBeforeTheCollectedRequests() throws Exception {
        List<Class<?>> classes = loadedApplication(260);
        Class<?> named = loaded("lib.Named", LIB);
        deferred.retransform(new HashSet<String>(Collections.singleton("lib.Named")));
        clock = new long[] {0, 500};

        run(frame("app.Main", "main"));

        settle();
        assertEquals(Arrays.asList(classes.subList(0, 250), classes.subList(250, 260),
                Collections.<Class<?>>singletonList(named)), jvm.retransformCalls);
    }

    /** @return what {@link #read} has when the files of these classes are asked for after so many calls */
    private static List<String> filesOf(List<Class<?>> classes, int calls) {
        List<String> ret = new ArrayList<String>();
        for (Class<?> c : classes) {
            ret.add(calls + " " + c.getName().replace('.', '/') + ".class");
        }
        return ret;
    }

    @Test
    public void theFilesOfOwnClassesAreReadBeforeTheirBlock() throws Exception {
        loaded("lib.Probed", LIB);
        List<Class<?>> own = loadedApplication(260);
        agent.getSpyLib().add(definition("a", "lib.Probed", "app.C7"));

        run(frame("app.Main", "main"));

        settle();
        // the first block: lib.Probed, app.C7 and 248 more
        List<Class<?>> order = new ArrayList<Class<?>>(own);
        order.add(0, order.remove(7));
        List<String> expected = filesOf(order.subList(0, 249), 0);
        expected.addAll(filesOf(order.subList(249, 260), 1));
        assertEquals(expected, read);
    }

    @Test
    public void theFilesOfClassesLeftToTheBackgroundAreReadThere() throws Exception {
        List<Class<?>> own = loadedApplication(600);
        clock = new long[] {0, 500};
        CountDownLatch gate = holdBackground();

        run(frame("app.Main", "main"));

        List<String> expected = filesOf(own.subList(0, 250), 0);
        assertEquals(expected, read);
        gate.countDown();
        settle();
        expected.addAll(filesOf(own.subList(250, 500), 1));
        expected.addAll(filesOf(own.subList(500, 600), 2));
        assertEquals(expected, read);
    }

    @Test
    public void aRefusedClassIsNamedAtDebugAndTheOthersOfItsBlockAreDone() {
        Class<?> main = loaded("app.Main", APP);
        jvm.refused.add(loaded("app.Refused", APP));
        Class<?> own = loaded("app.Own", APP);
        Class<?> probed = loaded("lib.Probed", LIB);
        agent.getSpyLib().add(definition("a", "lib.Probed", "app.Own"));

        run(frame("app.Main", "main"));

        assertRetransformed(own, probed, main);
        assertEquals(Arrays.asList("DEBUG Error when trying to retransform class:app.Refused",
                "DEBUG pass: replay=0 select=0 retransform=0 probes=2 own=3 blocks=1 left=0 refused=1"), logged());
    }

    @Test
    public void aFailedPassIsLoggedAndGivesTheRequestsByDefinitionBack() throws Exception {
        Class<?> named = loaded("lib.Named", LIB);
        Class<?> probed = loaded("lib.Probed", LIB);
        Class<?> later = loaded("lib.Later", LIB);
        deferred.retransform(new HashSet<String>(Collections.singleton("lib.Named")));
        agent.getSpyLib().add(definition("a", "lib.Probed"));
        Error failure = new NoClassDefFoundError("thrown while scanning");
        jvm.onNextScan = () -> jvm.onNextScan = () -> {
            throw failure;
        };

        run(frame("app.Main", "main"));

        settle();
        assertRetransformed(probed, named);
        assertEquals(Collections.singletonList("ERROR Error instrumenting the classes loaded before the start."),
                logged());
        assertSame(failure, trapper.getAll().stream().filter(m -> "LoadedClasses".equals(m.getTag())).findFirst()
                .get().getE());
        assertTrue(deferred.retransform(new HashSet<String>(Collections.singleton("lib.Later"))));
        settle();
        assertRetransformed(probed, named, later);
    }

    @Test
    public void withoutSpyThereIsNoPassAndRequestsArePassedOn() throws Exception {
        agent.shutdown();
        createAgent("no");
        loaded("app.Main", APP);
        Class<?> before = loaded("lib.Before", LIB);
        Class<?> after = loaded("lib.After", LIB);
        deferred.retransform(new HashSet<String>(Collections.singleton("lib.Before")));

        run(frame("app.Main", "main"));

        deferred.retransform(new HashSet<String>(Collections.singleton("lib.After")));
        settle();
        assertEquals(new HashSet<Object>(Arrays.asList(Collections.singletonList(before),
                Collections.singletonList(after))), new HashSet<Object>(jvm.retransformCalls));
        assertEquals(Collections.emptyList(), logged());
    }
}
