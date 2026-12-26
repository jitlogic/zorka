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

import com.jitlogic.zorka.embedded.BridgeFixture.TestAcceptor;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import static org.junit.Assert.*;

/** Registration, order, removal and failures of the services that the application offers. */
public class BridgeUnitTest {

    @Rule
    public final BridgeFixture bridge = new BridgeFixture();

    private final TestAcceptor acceptor = bridge.acceptor;

    /** Name of the service that the test acceptor takes. */
    private static final String NAME = "test";

    @Before
    public void open() {
        bridge.registry.accept(NAME, "Another one waits.", acceptor);
        Bridge.open(bridge.registry);
    }

    private static void assertNothing(Runnable removal) {
        assertSame(Bridge.NOTHING, removal);
        removal.run();
    }

    @Test
    public void theApplicationsSideNeedsNoTypeOfTheAgent() throws Exception {
        BiFunction<String, Object, Object> app = BridgeFixture.newAppSide();
        assertNull("parent", app.getClass().getClassLoader().getParent());

        Runnable removal = (Runnable) app.apply("provide", NAME);
        acceptor.active.call("a call");

        assertEquals(Collections.singletonList("a call"), app.apply("received", null));
        assertNull(app.apply("find", "unknown"));
        removal.run();
        assertNull(acceptor.active);
    }

    @Test
    public void withoutARunningAgentThereIsNoServiceAndNothingIsKept() {
        Bridge.open(null);

        assertNull(Bridge.find(Bridge.METRICS));
        assertNull(Bridge.find(null));
        assertNothing(Bridge.provide(NAME, "a"));
        assertNothing(Bridge.provide(null, null));
        assertEquals(Collections.emptyList(), acceptor.events);
    }

    @Test
    public void aNameThatThisRuntimeDoesNotTakeIsNoFailure() {
        assertNothing(Bridge.provide("newer", "a"));

        assertNull(Bridge.find("newer"));
        assertNull(Bridge.find(null));
        assertEquals(1, bridge.lines(ZorkaLogLevel.DEBUG).size());
        assertTrue(bridge.lines(ZorkaLogLevel.DEBUG).get(0).contains("newer"));
        assertEquals(0, bridge.errors());
    }

    @Test
    public void withoutANameOrAServiceItIsAFailure() {
        assertNothing(Bridge.provide(null, "a"));
        assertNothing(Bridge.provide(NAME, null));

        assertEquals(2, bridge.errors());
        assertEquals(2, bridge.lines(ZorkaLogLevel.WARN).size());
    }

    @Test
    public void aServiceThatCannotBeUnpackedIsRefusedAndTheNextOneIsTaken() {
        acceptor.refusal = new ClassCastException("no Map");
        assertNothing(Bridge.provide(NAME, "a"));
        acceptor.refusal = null;
        acceptor.unpacksToNull = true;
        assertNothing(Bridge.provide(NAME, "b"));
        acceptor.unpacksToNull = false;
        Bridge.provide(NAME, "c");

        assertEquals(Collections.singletonList("+c"), acceptor.events);
        assertEquals(2, bridge.errors());
        assertEquals(2, bridge.lines(ZorkaLogLevel.WARN).size());
        assertEquals("WARN The service test failed: java.lang.ClassCastException: no Map."
                        + " Further failures are only counted (BridgeErrors). [with stack trace]",
                bridge.lines(ZorkaLogLevel.WARN).get(0));
    }

    @Test
    public void theOldestIsActiveAndTheOthersFollowInTheirOrder() {
        Runnable a = Bridge.provide(NAME, "a");
        Runnable b = Bridge.provide(NAME, "b");
        Bridge.provide(NAME, "c");
        assertEquals(Collections.singletonList("+a"), acceptor.events);

        b.run();
        assertEquals(Collections.singletonList("+a"), acceptor.events);
        a.run();
        assertEquals(Arrays.asList("+a", "-a (closed)", "+c"), acceptor.events);
        a.run();
        b.run();
        assertEquals(Arrays.asList("+a", "-a (closed)", "+c"), acceptor.events);
        assertEquals("c", acceptor.active.service);
    }

    @Test
    public void theSameObjectTwiceIsTwoRegistrations() {
        Runnable first = Bridge.provide(NAME, "a");
        Runnable second = Bridge.provide(NAME, "a");
        assertNotSame(first, second);

        second.run();
        second.run();
        assertEquals(Collections.singletonList("+a"), acceptor.events);
        first.run();
        assertEquals(Arrays.asList("+a", "-a (closed)"), acceptor.events);
    }

    @Test
    public void namesDoNotAffectEachOther() {
        TestAcceptor other = new TestAcceptor();
        ServiceRegistry registry = new ServiceRegistry();
        registry.accept(NAME, null, acceptor);
        registry.accept("other", null, other);
        Bridge.open(registry);

        Bridge.provide(NAME, "a");
        Bridge.provide("other", "b");

        assertEquals("a", acceptor.active.service);
        assertEquals("b", other.active.service);
    }

    @Test
    public void thatOneWaitsIsSaidOnce() {
        Bridge.provide(NAME, "a");
        assertEquals(Collections.emptyList(), bridge.lines(ZorkaLogLevel.WARN));

        Bridge.provide(NAME, "b").run();
        Bridge.provide(NAME, "c");

        assertEquals(Collections.singletonList("WARN Another one waits."), bridge.lines(ZorkaLogLevel.WARN));
        assertEquals(0, bridge.errors());
    }

    @Test
    public void withoutAWaitingMessageNothingIsSaid() {
        ServiceRegistry registry = new ServiceRegistry();
        registry.accept(NAME, null, acceptor);
        Bridge.open(registry);

        Bridge.provide(NAME, "a");
        Bridge.provide(NAME, "b");

        assertEquals(Collections.emptyList(), bridge.lines(ZorkaLogLevel.WARN));
    }

    @Test
    public void anAcceptorThatThrowsKeepsNobodyFromTheirTurn() {
        acceptor.activateFailure = new IllegalStateException("activate");
        Runnable a = Bridge.provide(NAME, "a");
        assertNotSame(Bridge.NOTHING, a);
        acceptor.activateFailure = null;
        acceptor.deactivateFailure = new IllegalStateException("deactivate");
        Bridge.provide(NAME, "b");

        a.run();

        assertEquals(Arrays.asList("+a", "-a (closed)", "+b"), acceptor.events);
        assertEquals("b", acceptor.active.service);
        assertEquals(2, bridge.errors());
    }

    @Test(timeout = 30000)
    public void aRemovalDoesNotWaitForARunningCallWhoseFailureIsNoneThen() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch removed = new CountDownLatch(1);
        Consumer<Object> blocking = argument -> {
            inside.countDown();
            try {
                removed.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            throw new IllegalStateException("the context is closed");
        };
        Runnable removal = Bridge.provide(NAME, blocking);
        TestAcceptor.Registered active = acceptor.active;
        Thread caller = new Thread(() -> active.call("a call"));
        caller.start();
        assertTrue(inside.await(10, TimeUnit.SECONDS));

        removal.run();
        assertTrue("the call has ended", caller.isAlive());
        removed.countDown();
        caller.join();

        assertEquals(0, bridge.errors());
        assertEquals(Collections.emptyList(), bridge.lines(ZorkaLogLevel.WARN));
    }

    /*
     * The loader of the application is collected, while its Runnable is still held. The application's side is made in a
     * method of its own: a local variable of the test would keep it.
     */

    private static final class Provided {
        final Runnable removal;
        final WeakReference<ClassLoader> loader;

        Provided(Runnable removal, WeakReference<ClassLoader> loader) {
            this.removal = removal;
            this.loader = loader;
        }
    }

    private static Provided provideFromTheApplication(String name, boolean failing) throws Exception {
        BiFunction<String, Object, Object> app = BridgeFixture.newAppSide();
        app.apply("failing", failing);
        return new Provided((Runnable) app.apply("provide", name),
                new WeakReference<ClassLoader>(app.getClass().getClassLoader()));
    }

    private static void assertCollected(Provided app) throws Exception {
        app.removal.run();
        assertTrue("the class loader is not collected", BridgeFixture.gone(app.loader));
    }

    @Test
    public void theLoaderOfAnActiveServiceIsCollectedAfterItsRemoval() throws Exception {
        Provided app = provideFromTheApplication(NAME, false);
        acceptor.active.call("a call");
        System.gc();
        assertNotNull("held while registered", app.loader.get());

        assertCollected(app);
    }

    @Test
    public void theLoaderOfAWaitingServiceIsCollectedAfterItsRemoval() throws Exception {
        Bridge.provide(NAME, "a");

        assertCollected(provideFromTheApplication(NAME, false));
        assertEquals("a", acceptor.active.service);
    }

    @Test
    public void theLoaderOfAServiceThatFailedIsCollectedAfterItsRemoval() throws Exception {
        Provided app = provideFromTheApplication(NAME, true);
        for (int i = 0; i < 3; i++) {
            acceptor.active.call("a call");
        }
        assertEquals(3, bridge.errors());
        assertEquals(1, bridge.lines(ZorkaLogLevel.WARN).size());

        assertCollected(app);
    }

    @Test
    public void nothingIsKeptOfAServiceThatIsNotTaken() throws Exception {
        assertCollected(provideFromTheApplication("newer", false));
        acceptor.unpacksToNull = true;
        assertCollected(provideFromTheApplication(NAME, false));
    }
}
