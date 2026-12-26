package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.common.util.AgentThreadFactory;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** {@link AgentThreadFactory}: the thread that constructs an {@link AgentThread} decides what it inherits. */
public class AgentThreadFactoryUnitTest {

    /** What a thread inherits from the thread that constructs it. */
    private static final InheritableThreadLocal<String> LOCAL = new InheritableThreadLocal<String>();

    @After
    public void constructDirectly() {
        AgentThreadFactory.constructDirectly();
        LOCAL.remove();
    }

    private static ClassLoader newLoader() {
        return new URLClassLoader(new URL[0], AgentThreadFactoryUnitTest.class.getClassLoader());
    }

    /**
     * Switches the constructing thread on from a thread of its own, which has this context class loader and no value
     * of {@link #LOCAL}: the thread that switches it on constructs directly, so it must not be the test's thread.
     */
    private static void useConstructingThread(ClassLoader loader) throws InterruptedException {
        Thread helper = new Thread(() -> {
            LOCAL.remove();
            AgentThreadFactory.useConstructingThread();
        });
        helper.setContextClassLoader(loader);
        helper.setPriority(Thread.MIN_PRIORITY);
        helper.start();
        helper.join(5000);
        assertFalse("still switching on", helper.isAlive());
    }

    /** Runs the thread and returns the value of {@link #LOCAL} it sees. */
    private static String inheritedBy(AgentThread thread, AtomicReference<String> seen) throws InterruptedException {
        thread.start();
        thread.join(5000);
        return seen.get();
    }

    @Test(timeout = 10000)
    public void byDefaultTheThreadInheritsFromItsCaller() throws Exception {
        Thread current = Thread.currentThread();
        ClassLoader saved = current.getContextClassLoader();
        ClassLoader loader = new URLClassLoader(new URL[0], saved);
        current.setContextClassLoader(loader);
        LOCAL.set("caller");
        try {
            AtomicReference<String> seen = new AtomicReference<String>();
            AgentThread named = AgentThreadFactory.newThread(() -> seen.set(LOCAL.get()), "factory-test");

            assertEquals("factory-test", named.getName());
            assertSame(loader, named.getContextClassLoader());
            assertEquals("caller", inheritedBy(named, seen));
            assertSame(loader, AgentThreadFactory.newThread(() -> { }).getContextClassLoader());
        } finally {
            current.setContextClassLoader(saved);
            LOCAL.remove();
        }
    }

    @Test(timeout = 10000)
    public void withTheConstructingThreadTheThreadInheritsNothingFromItsCaller() throws Exception {
        ClassLoader own = newLoader();
        useConstructingThread(own);
        Thread current = Thread.currentThread();
        ClassLoader saved = current.getContextClassLoader();
        current.setContextClassLoader(newLoader());
        LOCAL.set("caller");
        try {
            AtomicReference<String> seen = new AtomicReference<String>("not run");
            AgentThread named = AgentThreadFactory.newThread(() -> seen.set(LOCAL.get()), "factory-test");
            AgentThread unnamed = AgentThreadFactory.newThread(() -> { });

            assertEquals("factory-test", named.getName());
            // the flags of ZORKA-threads, not of the thread that switched it on (MIN_PRIORITY, no daemon)
            assertTrue(named.isDaemon());
            assertEquals(Thread.NORM_PRIORITY, named.getPriority());
            assertSame(own, named.getContextClassLoader());
            assertSame(own, unnamed.getContextClassLoader());
            assertNull(inheritedBy(named, seen));
        } finally {
            current.setContextClassLoader(saved);
        }
    }

    @Test(timeout = 10000)
    public void theThreadThatSwitchedItOnConstructsDirectly() throws Exception {
        ClassLoader later = newLoader();
        AtomicReference<AgentThread> constructed = new AtomicReference<AgentThread>();
        Thread owner = new Thread(() -> {
            AgentThreadFactory.useConstructingThread();
            Thread.currentThread().setContextClassLoader(later); // ZORKA-threads does not have this one
            constructed.set(AgentThreadFactory.newThread(() -> { }));
        });
        owner.start();
        owner.join(5000);

        assertSame(later, constructed.get().getContextClassLoader());
    }

    @Test(timeout = 10000)
    public void aFailingConstructorPassesItsFailureToTheCallerAndTheNextRequestIsServed() throws Exception {
        ClassLoader own = newLoader();
        useConstructingThread(own);

        try {
            AgentThreadFactory.newThread(() -> { }, null); // Thread refuses a null name
            fail("expected a NullPointerException");
        } catch (NullPointerException expected) {
            // from the constructor
        }

        assertSame(own, AgentThreadFactory.newThread(() -> { }).getContextClassLoader());
    }

    @Test(timeout = 10000)
    public void anInterruptedCallerGetsItsThreadAndKeepsTheFlag() throws Exception {
        ClassLoader own = newLoader();
        useConstructingThread(own);

        for (int i = 0; i < 100; i++) {
            Thread.currentThread().interrupt();
            AgentThread thread = AgentThreadFactory.newThread(() -> { });
            assertTrue("interrupt flag of the caller was lost", Thread.interrupted());
            assertSame(own, thread.getContextClassLoader());
        }
    }

    @Test(timeout = 30000)
    public void noCallerWaitsForeverWhenTheConstructingThreadIsEnded() throws Exception {
        AtomicBoolean done = new AtomicBoolean();
        AtomicInteger constructed = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        List<Thread> callers = new ArrayList<Thread>();
        for (int i = 0; i < 4; i++) {
            Thread caller = new Thread(() -> {
                while (!done.get()) {
                    if (AgentThreadFactory.newThread(() -> { }) != null) {
                        constructed.incrementAndGet();
                    }
                }
            });
            caller.setDaemon(true);
            caller.setUncaughtExceptionHandler((t, e) -> failure.set(e));
            callers.add(caller);
            caller.start();
        }

        for (int i = 0; i < 200; i++) {
            useConstructingThread(getClass().getClassLoader());
            if (i % 4 == 0) {
                useConstructingThread(getClass().getClassLoader()); // replaces the one at work
            }
            int before = constructed.get();
            while (constructed.get() < before + 4) {
                Thread.yield();
            }
            AgentThreadFactory.constructDirectly();
        }
        done.set(true);

        for (Thread caller : callers) {
            caller.join(5000);
            assertFalse("a caller waits forever", caller.isAlive());
        }
        assertNull(failure.get());
        for (int i = 0; i < 500 && constructingThreads() > 0; i++) {
            Thread.sleep(10);
        }
        assertEquals("constructing threads left", 0, constructingThreads());
    }

    private static int constructingThreads() {
        int n = 0;
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if ("ZORKA-threads".equals(t.getName()) && t.isAlive()) {
                n++;
            }
        }
        return n;
    }

    /** Asks for a thread with a target of its own and keeps neither. */
    private static WeakReference<Runnable> askWithTargetOfItsOwn() {
        AtomicInteger runs = new AtomicInteger();
        Runnable target = () -> runs.incrementAndGet(); // captures, so it is an object of its own
        AgentThreadFactory.newThread(target);
        return new WeakReference<Runnable>(target);
    }

    /** Asks for a thread on a thread of its own and keeps neither. */
    private static WeakReference<Thread> askOnThreadOfItsOwn() throws InterruptedException {
        Thread caller = new Thread(() -> AgentThreadFactory.newThread(() -> { }));
        caller.start();
        caller.join(5000);
        return new WeakReference<Thread>(caller);
    }

    private static void assertCollected(String what, WeakReference<?> ref) throws InterruptedException {
        for (int i = 0; i < 500 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(what + " of a finished request is still held", ref.get());
    }

    @Test(timeout = 30000)
    public void theConstructingThreadKeepsNothingOfAFinishedRequest() throws Exception {
        useConstructingThread(getClass().getClassLoader());

        assertCollected("the target", askWithTargetOfItsOwn());
        assertCollected("the caller", askOnThreadOfItsOwn());
    }

    @Test(timeout = 20000)
    public void aVirtualCallerGetsItsThreadAndKeepsItsInterruptFlag() throws Exception {
        Method startVirtual = null;
        try {
            startVirtual = Thread.class.getMethod("startVirtualThread", Runnable.class);
        } catch (NoSuchMethodException e) {
            Assume.assumeNoException("no virtual threads before JDK 21", e);
        }
        ClassLoader own = newLoader();
        useConstructingThread(own);

        AtomicInteger good = new AtomicInteger();
        Thread virtual = (Thread) startVirtual.invoke(null, (Runnable) () -> {
            for (int i = 0; i < 1000; i++) {
                boolean interrupt = i % 2 == 0;
                if (interrupt) {
                    Thread.currentThread().interrupt();
                }
                AgentThread thread = AgentThreadFactory.newThread(() -> { });
                if (thread.getContextClassLoader() == own && Thread.interrupted() == interrupt) {
                    good.incrementAndGet();
                }
            }
        });
        virtual.join(10000);

        assertFalse("the virtual caller still waits", virtual.isAlive());
        assertEquals(1000, good.get());
    }
}
