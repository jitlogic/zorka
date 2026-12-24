package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.AnnotatedMethod;
import com.jitlogic.zorka.api.AnnotationHandler;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.core.spy.SpyClassTransformer;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.test.spy.support.MentioningFixture;
import com.jitlogic.zorka.core.test.spy.support.TestClass1;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** Definitions a handler registered with {@code onAnnotations} returns, applied to classes being loaded. */
public class AnnotationCallbackUnitTest extends AnnotationTestBase {

    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;

    @Before
    public void swapTrapper() {
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // takes over what the replaced one held
    }

    @After
    public void restoreTrapper() {
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private List<String> errors() {
        List<String> ret = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == ZorkaLogLevel.ERROR && m.getMsg().contains(FIX)) {
                ret.add(m.getMsg());
            }
        }
        return ret;
    }

    /** Gives the definition to the one method whose own {@code Mark} has the value. */
    private static AnnotationHandler marked(String value, SpyDefinition... sdefs) {
        return m -> has(m, value) ? Arrays.asList(sdefs) : Collections.<SpyDefinition>emptyList();
    }

    private static boolean has(AnnotatedMethod m, String value) {
        return m.annotations().stream().anyMatch(a -> value.equals(a.values().get("value")));
    }

    private static boolean contains(byte[] classFile, String text) {
        return new String(classFile, StandardCharsets.ISO_8859_1).contains(text);
    }

    private SpyClassTransformer newTransformer() {
        return new SpyClassTransformer(agentInstance.getSymbolRegistry(), agentInstance.getTracer(), config,
                new MethodCallStatistics(), agentInstance.getRetransformer());
    }

    private SpyLib newSpy(SpyClassTransformer transformer) {
        return new SpyLib(transformer, mBeanServerRegistry, agentInstance.getRetransformer(),
                agentInstance.getSpyStateShelfSet());
    }

    @Test
    public void onlyTheOverloadItWasReturnedForIsInstrumented() throws Exception {
        spy.onAnnotations(PKG, marked("two", spy.instance("two").onEnter(spy.fetchArg("A", 1), (SpyProcessor) rec -> {
            events.add("two:" + rec.get("A"));
            return rec;
        })));
        Object obj = newFixture(new Loader());

        assertEquals("Sx", obj.getClass().getMethod("overloaded", String.class).invoke(obj, "x"));
        assertEquals("I5", obj.getClass().getMethod("overloaded", int.class).invoke(obj, 5));

        assertEquals(Collections.singletonList("two:5"), events);
    }

    @Test
    public void definitionsOfOtherModulesApplyFirst() throws Exception {
        spy.onAnnotations(PKG, marked("throws", spy.instance("a1").onEnter(event("a1")).onError(event("a1:error")),
                spy.instance("a2").onEnter(event("a2"))));
        spy.add(spy.instance("other").onEnter(event("other")).include(spy.byMethod(FIX, "failing")));
        Object obj = newFixture(new Loader());

        assertTrue(invoke(obj, "failing") instanceof IllegalStateException);

        assertEquals(Arrays.asList("other", "a1", "a2", "a1:error"), events);
    }

    @Test
    public void handlersOfTwoRegistrationsBothApply() throws Exception {
        spy.onAnnotations(PKG, marked("throws", spy.instance("first").onEnter(event("first"))));
        spy.onAnnotations(PKG, marked("throws", spy.instance("second").onEnter(event("second"))));

        invoke(newFixture(new Loader()), "failing");

        assertEquals(Arrays.asList("first", "second"), events);
    }

    @Test
    public void bridgeMethodIsNotCountedTwice() throws Exception {
        spy.onAnnotations(PKG, marked("bridged", spy.instance("bridged").onEnter(event("bridged"))));
        Object obj = newFixture(new Loader());

        obj.getClass().getMethod("apply", Object.class).invoke(obj, "x");

        assertEquals(Collections.singletonList("bridged"), events);
    }

    @Test
    public void classWithoutTheAnnotationsComesOutAsWithoutAHandler() throws Exception {
        for (String cls : Arrays.asList(TestClass1.class.getName(), MentioningFixture.class.getName())) {
            SpyClassTransformer with = newTransformer(), without = newTransformer();
            newSpy(with).onAnnotations(PKG, m -> {
                seen.add(m);
                return Collections.singletonList(spy.instance("never"));
            });
            assertNull(cls, transform(without, new Loader(), cls, classFile(cls)));
            assertNull(cls, transform(with, new Loader(), cls, classFile(cls)));

            for (SpyClassTransformer t : Arrays.asList(with, without)) {
                t.add(spy.instance("other").onEnter(event("other")).include(spy.byMethod(cls, "*")));
            }
            byte[] expected = transform(without, new Loader(), cls, classFile(cls));
            assertNotNull(cls, expected);
            assertArrayEquals(cls, expected, transform(with, new Loader(), cls, classFile(cls)));
        }
        assertEquals("handler calls", Collections.emptyList(), seen);
    }

    @Test
    public void emptyAndNullResultsLeaveTheClassAlone() throws Exception {
        spy.onAnnotations(PKG, m -> null);
        spy.onAnnotations(PKG, m -> Collections.emptyList());

        assertNull(transform(new Loader(), FIX, classFile(FIX)));
    }

    @Test
    public void failingHandlerLeavesTheClassToOtherDefinitionsAndIsLoggedOnce() throws Exception {
        spy.onAnnotations(PKG, m -> {
            seen.add(m);
            if (seen.size() == 2) {
                throw new IllegalStateException("handler boom");
            }
            return Collections.singletonList(spy.instance("ann").onEnter(event("ann")));
        });
        spy.add(spy.instance("other").onEnter(event("other")).include(spy.byMethod(FIX, "*")));
        Loader loader = new Loader();
        Object obj = newFixture(loader);
        transform(loader, FIX, classFile(FIX));

        invoke(obj, "full");
        invoke(obj, "failing");

        assertEquals("all or nothing", 0, Collections.frequency(events, "ann"));
        assertEquals(2, Collections.frequency(events, "other"));
        assertEquals("not asked again", 2, seen.size());
        assertEquals(errors().toString(), 1, errors().size());
        assertTrue(errors().get(0), errors().get(0).contains("handler boom"));
    }

    @Test
    public void definitionWithMatchersIsAnErrorOfTheHandler() throws Exception {
        spy.onAnnotations(PKG, marked("throws", spy.instance("m").include(spy.byMethod(FIX, "failing"))));

        assertNull(transform(new Loader(), FIX, classFile(FIX)));
        assertEquals(errors().toString(), 1, errors().size());
    }

    @Test
    public void argumentBeyondTheMethodsOwnIsRefused() throws Exception {
        spy.onAnnotations(PKG, marked("throws", spy.instance("arg").onEnter(spy.fetchArg("A", 1))));

        assertNull(transform(new Loader(), FIX, classFile(FIX)));
        assertEquals(errors().toString(), 1, errors().size());
        assertTrue(errors().get(0), errors().get(0).contains("beyond method argument list"));
    }

    @Test
    public void emptyDefinitionMakesTheMethodATracePoint() throws Exception {
        spy.onAnnotations(PKG, marked("one", spy.instance("point")));

        tracer.setTraceSpyMethods(true);
        byte[] traced = transform(new Loader(), FIX, classFile(FIX));
        assertTrue(contains(traced, "traceEnter"));
        assertTrue(contains(traced, "traceReturn"));

        tracer.setTraceSpyMethods(false);
        byte[] untraced = transform(new Loader(), FIX, classFile(FIX));
        assertFalse(untraced != null && contains(untraced, "traceEnter"));
    }

    @Test
    public void packageAndHandlerAreRequired() {
        for (String pkg : new String[]{null, ""}) {
            try {
                spy.onAnnotations(pkg, m -> null);
                fail("accepted " + pkg);
            } catch (IllegalArgumentException expected) {
                // refused
            }
        }
        try {
            spy.onAnnotations(PKG, null);
            fail("accepted a null handler");
        } catch (NullPointerException expected) {
            // refused
        }
    }
}
