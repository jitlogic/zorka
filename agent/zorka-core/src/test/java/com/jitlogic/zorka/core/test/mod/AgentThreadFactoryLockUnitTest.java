package com.jitlogic.zorka.core.test.mod;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.common.util.AgentThreadFactory;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import com.jitlogic.zorka.core.util.DaemonThreadFactory;
import org.junit.After;
import org.junit.Test;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * The thread that switched the constructing thread on waits for the lock of the Module Registry, and the thread that
 * holds it asks for an Agent thread: it gets one, as {@code ZORKA-threads} waits for no lock of the agent.
 */
public class AgentThreadFactoryLockUnitTest extends ZorkaFixture {

    /** Created under the lock of the Module Registry: asks for a thread once {@link #other} waits for that lock. */
    public static class AskingModule extends AgentModule {
        public AskingModule(ModuleContext ctx, Runnable inside) {
            super(ctx);
            inside.run();
        }
    }

    public static class PlainModule extends AgentModule {
        public PlainModule(ModuleContext ctx) {
            super(ctx);
        }
    }

    private final CountDownLatch underLock = new CountDownLatch(1);
    private final AtomicReference<Thread> constructed = new AtomicReference<Thread>();
    private final AtomicReference<AgentModule> otherModule = new AtomicReference<AgentModule>();
    private final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();

    /** The thread that switches the constructing thread on and then needs the lock. */
    private Thread other;

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(ModuleCatalog.of(
            ModuleCatalog.entry("asking", AskingModule.class.getName(),
                ctx -> new AskingModule(ctx, this::askForThread)),
            ModuleCatalog.entry("plain", PlainModule.class.getName(), PlainModule::new)));
    }

    @After
    public void constructDirectly() {
        AgentThreadFactory.constructDirectly(); // before the agent of the fixture is torn down
    }

    private static boolean waitsForTheRegistryLock(Thread t) {
        if (t.getState() != Thread.State.WAITING) {
            return false;
        }
        for (StackTraceElement frame : t.getStackTrace()) {
            if (ModuleRegistry.class.getName().equals(frame.getClassName())) {
                return true;
            }
        }
        return false;
    }

    private void askForThread() {
        underLock.countDown();
        while (!waitsForTheRegistryLock(other)) {
            Thread.yield();
        }
        constructed.set(new DaemonThreadFactory("lock-test").newThread(() -> { }));
    }

    private static Thread thread(ClassLoader loader, AtomicReference<Throwable> failure, Runnable task) {
        Thread t = new Thread(task);
        t.setDaemon(true);
        t.setContextClassLoader(loader);
        t.setUncaughtExceptionHandler((thread, e) -> failure.set(e));
        return t;
    }

    @Test(timeout = 10000)
    public void theHolderOfTheLockGetsAThreadWhileTheSwitchingThreadWaitsForTheLock() throws Exception {
        ModuleRegistry registry = agentInstance.getModuleManager().registry();
        ClassLoader switching = new URLClassLoader(new URL[0], getClass().getClassLoader());
        ClassLoader asking = new URLClassLoader(new URL[0], getClass().getClassLoader());
        CountDownLatch switchedOn = new CountDownLatch(1);

        other = thread(switching, failure, () -> {
            AgentThreadFactory.useConstructingThread();
            switchedOn.countDown();
            try {
                assertTrue(underLock.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            otherModule.set(registry.create("plain"));
        });
        Thread holder = thread(asking, failure, () -> registry.create("asking"));
        other.start();
        assertTrue(switchedOn.await(5, TimeUnit.SECONDS));
        holder.start();

        holder.join();
        other.join();

        assertNull(failure.get());
        assertNotNull("the holder of the lock got no thread", constructed.get());
        assertSame("constructed on ZORKA-threads", switching, constructed.get().getContextClassLoader());
        assertNotNull("the thread that waited for the lock went on", otherModule.get());
    }
}
