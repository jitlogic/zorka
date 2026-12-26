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

import com.example.embedded.bridge.SpansSide;
import com.jitlogic.zorka.core.bridge.SpanConsumer;
import com.jitlogic.zorka.core.bridge.SpanControl;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.junit.Assert.*;

/** The services {@code spans} and {@code span-control} between an application of JDK types and the tracer's side. */
public class BridgeSpansUnitTest {

    private static final String WAITING = "WARN Another application context offers the service spans. Zorka's Spans go to"
            + " the tracing of the oldest context; the next one follows when that closes.";

    /** Stands in for the tracer. */
    private static final class TestControl implements SpanControl {
        final List<String> ids = new ArrayList<String>();
        final List<SpanConsumer> removed = new ArrayList<SpanConsumer>();
        /** What was in the slot during each {@code removed}. */
        final List<SpanConsumer> activeMeanwhile = new ArrayList<SpanConsumer>();
        Set<String> groups = new HashSet<String>(Arrays.asList("servlet", "jdbc"));
        RuntimeException failure;

        @Override
        public void ids(String traceId, String parentId) {
            ids.add(traceId + "/" + parentId);
            fail();
        }

        @Override
        public Set<String> spanGroups() {
            fail();
            return groups;
        }

        @Override
        public void removed(SpanConsumer consumer) {
            removed.add(consumer);
            activeMeanwhile.add(SpanConsumer.active());
            fail();
        }

        private void fail() {
            if (failure != null) {
                throw failure;
            }
        }
    }

    @Rule
    public final BridgeFixture bridge = new BridgeFixture();

    private final TestControl control = new TestControl();

    @Before
    public void open() {
        SpanService.addTo(bridge.registry, control);
        Bridge.open(bridge.registry);
    }

    @After
    public void clearTheSlot() {
        SpanConsumer.setActive(null);
    }

    /** With the texts of the application's own objects. */
    private static List<String> received(BiFunction<String, Object, Object> app) {
        List<String> calls = new ArrayList<String>();
        for (Object call : (List<?>) app.apply("received", null)) {
            calls.add(String.valueOf(call));
        }
        return calls;
    }

    private static BiFunction<String, Object, Object> newSpansSide() throws Exception {
        return BridgeFixture.newAppSide(SpansSide.class);
    }

    /*
     * Payloads
     */

    @Test
    public void everyOperationReachesTheApplicationAndItsResultComesBack() throws Exception {
        BiFunction<String, Object, Object> app = newSpansSide();
        assertNull("parent", app.getClass().getClassLoader().getParent());
        app.apply("provide", "spans");
        SpanConsumer consumer = SpanConsumer.active();
        assertFalse(consumer.idsOnly());
        List<String> headers = new ArrayList<String>();
        Function<String, String> getter = name -> "header " + name;

        Object[] begun = consumer.begin(null, "outer", "handed off", "server", 17L, getter);
        assertEquals("[link, trace id, parent id, span id]", Arrays.toString(begun));
        Object scope = consumer.enter(null, begun[0], "handed off");
        assertEquals("scope", scope.toString());
        assertEquals("captured", consumer.capture(null).toString());
        consumer.inject(null, begun[0], (name, value) -> headers.add(name + ": " + value));
        consumer.leave(null, scope);
        consumer.end(null, begun[0], 18L, "HTTP", Collections.<String, Object>singletonMap("http.route", "/"), "500",
                new IllegalStateException("application"), true);
        consumer.drop(null, begun[0]);

        assertEquals(Collections.singletonList("traceparent: of link"), headers);
        assertEquals(Arrays.asList(
                "[begin, outer, handed off, server, 17, " + getter + "]",
                "header traceparent",
                "[enter, link, handed off]",
                "[capture]",
                "[inject, link]",
                "[leave, scope]",
                "[end, link, 18, HTTP, {http.route=/}, 500, java.lang.IllegalStateException: application, true]",
                "[drop, link]"), received(app));
        List<?> begin = (List<?>) ((List<?>) app.apply("received", null)).get(0);
        assertSame(Long.class, begin.get(4).getClass());
        List<?> end = (List<?>) ((List<?>) app.apply("received", null)).get(6);
        assertSame(Long.class, end.get(2).getClass());
        assertSame(Boolean.class, end.get(7).getClass());
        assertEquals(0, bridge.errors());
    }

    @Test
    public void beginWithoutAResultWantsNoSpan() throws Exception {
        BiFunction<String, Object, Object> app = newSpansSide();
        app.apply("no span", true);
        app.apply("provide", "spans");

        assertNull(SpanConsumer.active().begin(null, null, null, null, 17L, null));

        assertEquals(Collections.singletonList("[begin, null, null, null, 17, null]"), received(app));
        assertEquals(0, bridge.errors());
    }

    @Test
    public void theApplicationReachesTheTracersSide() throws Exception {
        BiFunction<String, Object, Object> app = newSpansSide();

        app.apply("ids", new String[] {"trace", "parent"});
        app.apply("ids", new String[] {"trace", null});

        assertEquals(Arrays.asList("trace/parent", "trace/null"), control.ids);
        assertEquals(new HashSet<String>(Arrays.asList("servlet", "jdbc")), app.apply("spanGroups", null));
        assertNotSame("a copy", control.groups, app.apply("spanGroups", null));
        assertEquals(0, bridge.errors());
    }

    @Test
    public void withoutATracersSideIdsAreIgnoredAndThereAreNoGroups() throws Exception {
        ServiceRegistry registry = new ServiceRegistry();
        SpanService.addTo(registry, SpanControl.NONE);
        Bridge.open(registry);
        BiFunction<String, Object, Object> app = newSpansSide();

        app.apply("ids", new String[] {"trace", "parent"});

        assertEquals(Collections.emptySet(), app.apply("spanGroups", null));
        assertEquals(0, bridge.errors());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void aFailureOfTheTracersSideIsNoneForTheApplication() {
        Map<String, Object> operations = (Map<String, Object>) Bridge.find("span-control");
        BiConsumer<Object, Object> ids = (BiConsumer<Object, Object>) operations.get("ids");
        Supplier<Set<String>> groups = (Supplier<Set<String>>) operations.get("spanGroups");

        ids.accept(1, "a trace id that is no text");
        control.groups = null;
        assertEquals(Collections.emptySet(), groups.get());
        control.failure = new IllegalStateException("tracer");
        ids.accept("trace", "parent");
        assertEquals(Collections.emptySet(), groups.get());

        assertEquals(4, bridge.errors());
        assertEquals("one for the service", 1, bridge.lines(ZorkaLogLevel.WARN).size());
        assertTrue(bridge.lines(ZorkaLogLevel.WARN).get(0).startsWith("WARN The service span-control failed: "));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void everyCallerGetsTheSameMapWhichNobodyCanChange() {
        Map<String, Object> operations = (Map<String, Object>) Bridge.find("span-control");

        assertSame(operations, Bridge.find("span-control"));
        assertEquals(new HashSet<String>(Arrays.asList("ids", "spanGroups")), operations.keySet());
        try {
            operations.clear();
            fail("changed");
        } catch (UnsupportedOperationException e) {
            assertEquals(2, operations.size());
        }
    }

    /*
     * Registration
     */

    private static Map<String, Object> service(String state) {
        Map<String, Object> service = new HashMap<String, Object>();
        service.put("state", state);
        return service;
    }

    @Test
    public void aServiceWithOneOperationIsTakenAndUnknownNamesAreIgnored() {
        List<Object> dropped = new ArrayList<Object>();
        Consumer<Object> drop = dropped::add;
        Map<String, Object> service = service("ACTIVE");
        service.put("drop", drop);
        service.put("newer", 17);
        service.put("begin", null);

        Bridge.provide("spans", service);
        service.clear(); // the map is not kept

        SpanConsumer consumer = SpanConsumer.active();
        consumer.drop(null, "link");
        assertEquals(Collections.singletonList("link"), dropped);
        assertNull(consumer.begin(null, null, null, null, 0L, null));
        assertNull(consumer.enter(null, "link", null));
        assertNull(consumer.capture(null));
        consumer.leave(null, "scope");
        consumer.inject(null, "link", (name, value) -> fail(name));
        consumer.end(null, "link", 0L, "HTTP", null, null, null, true);
        assertEquals(0, bridge.errors());
    }

    @Test
    public void aServiceWithoutAValidStateIsRefused() {
        Map<String, Object> noText = service(null);
        noText.put("state", 1);
        Object[] refused = {service(null), service("active"), noText, new HashMap<String, Object>(), "no map"};

        for (int i = 0; i < refused.length; i++) {
            assertSame("service " + i, Bridge.NOTHING, Bridge.provide("spans", refused[i]));
            assertEquals("service " + i, i + 1, bridge.errors());
            assertEquals("service " + i, i + 1, bridge.lines(ZorkaLogLevel.WARN).size());
            assertNull("service " + i, SpanConsumer.active());
        }
        assertEquals(Collections.emptyList(), control.removed);
    }

    @Test
    public void anOperationOfAWrongTypeIsMissing() {
        Supplier<Object> capture = () -> "captured";
        Map<String, Object> service = service("ACTIVE");
        service.put("begin", "no function");
        service.put("capture", capture);

        Bridge.provide("spans", service);

        assertEquals(1, bridge.errors());
        assertEquals(1, bridge.lines(ZorkaLogLevel.WARN).size());
        assertTrue(bridge.lines(ZorkaLogLevel.WARN).get(0).contains("begin"));
        assertEquals("captured", SpanConsumer.active().capture(null));
        assertNull(SpanConsumer.active().begin(null, null, null, null, 0L, null));
        assertEquals(1, bridge.errors());
    }

    @Test
    public void theStateIsThatOfTheServiceAndEndsWithIt() {
        Runnable removal = Bridge.provide("spans", service("IDS_ONLY"));
        assertTrue(SpanConsumer.active().idsOnly());

        removal.run();
        assertNull(SpanConsumer.active());
        assertEquals(1, control.removed.size());

        Bridge.provide("spans", service("ACTIVE"));
        assertFalse(SpanConsumer.active().idsOnly());
    }

    @Test
    public void theNextServiceFollowsAfterTheTracerHasLeftTheFirst() {
        Runnable first = Bridge.provide("spans", service("ACTIVE"));
        SpanConsumer active = SpanConsumer.active();
        Runnable second = Bridge.provide("spans", service("IDS_ONLY"));
        Bridge.provide("spans", service("ACTIVE"));
        assertSame(active, SpanConsumer.active());
        assertEquals(Collections.singletonList(WAITING), bridge.lines(ZorkaLogLevel.WARN));

        first.run();
        SpanConsumer next = SpanConsumer.active();
        assertTrue(next.idsOnly());
        assertEquals(Collections.singletonList(active), control.removed);

        control.failure = new IllegalStateException("tracer");
        second.run();
        assertNotNull(SpanConsumer.active());
        assertFalse(SpanConsumer.active().idsOnly());
        assertEquals(Arrays.asList(active, next), control.removed);
        assertEquals("the slot is empty meanwhile", Arrays.asList(null, null), control.activeMeanwhile);
        assertEquals(1, bridge.errors());
    }

    @Test
    public void aScopeIsLeftThroughTheConsumerThatOpenedItAlsoAfterItsRemoval() throws Exception {
        BiFunction<String, Object, Object> app = newSpansSide();
        Runnable removal = (Runnable) app.apply("provide", "spans");
        SpanConsumer opener = SpanConsumer.active();
        Object scope = opener.enter(null, "link", null);
        removal.run();

        opener.leave(null, scope);
        app.apply("failing", true);
        opener.leave(null, scope);

        assertEquals(Arrays.asList("[enter, link, null]", "[leave, scope]", "[leave, scope]"), received(app));
        assertEquals("a failure after the removal is none", 0, bridge.errors());
        assertEquals(Collections.emptyList(), bridge.lines(ZorkaLogLevel.WARN));
    }

    /*
     * The loader of the application is collected, while its Runnable is still held.
     */

    /** Made in a method of its own, whose variables do not hold the loader. */
    private static final class Provided {
        final Runnable removal;
        final WeakReference<ClassLoader> loader;

        Provided(boolean failing) throws Exception {
            BiFunction<String, Object, Object> app = newSpansSide();
            app.apply("failing", failing);
            removal = (Runnable) app.apply("provide", "spans");
            loader = new WeakReference<ClassLoader>(app.getClass().getClassLoader());
        }

        void assertCollectedAfterItsRemoval() throws Exception {
            removal.run();
            assertTrue("the class loader is not collected", BridgeFixture.gone(loader));
        }
    }

    /** In a method of its own as well: the results are the application's. */
    private static void callOperations() {
        SpanConsumer consumer = SpanConsumer.active();
        Object[] begun = consumer.begin(null, null, null, null, 17L, null);
        Object scope = consumer.enter(null, begun != null ? begun[SpanConsumer.BEGUN_LINK] : null, consumer.capture(null));
        consumer.leave(null, scope);
    }

    /** {@link TestControl} would keep the removed consumer, and with it the loader. */
    private void openWithoutTestControl() {
        ServiceRegistry registry = new ServiceRegistry();
        SpanService.addTo(registry, SpanControl.NONE);
        Bridge.open(registry);
    }

    @Test
    public void theLoaderOfTheActiveServiceIsCollected() throws Exception {
        openWithoutTestControl();
        Provided app = new Provided(false);
        callOperations();
        System.gc();
        assertNotNull("held while registered", app.loader.get());

        app.assertCollectedAfterItsRemoval();
    }

    @Test
    public void theLoaderOfAWaitingServiceIsCollected() throws Exception {
        openWithoutTestControl();
        Bridge.provide("spans", service("ACTIVE"));

        new Provided(false).assertCollectedAfterItsRemoval();
        assertNotNull(SpanConsumer.active());
    }

    @Test
    public void theLoaderOfAServiceThatFailedIsCollected() throws Exception {
        openWithoutTestControl();
        Provided app = new Provided(true);
        callOperations();
        assertEquals(4, bridge.errors());
        assertEquals(1, bridge.lines(ZorkaLogLevel.WARN).size());

        app.assertCollectedAfterItsRemoval();
    }
}
