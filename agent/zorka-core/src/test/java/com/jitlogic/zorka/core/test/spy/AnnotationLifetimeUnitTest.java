package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.core.test.spy.support.TestClass1;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** How long the definitions of annotated methods, and their contexts, are kept. */
public class AnnotationLifetimeUnitTest extends AnnotationTestBase {

    /** Registers a handler that gives every method one and the same definition. */
    private AutoCloseable register() {
        SpyDefinition shared = spy.instance("ann").onEnter(event("ann"));
        return spy.registerAnnotations(PKG, m -> {
            seen.add(m);
            return Collections.singletonList(shared);
        });
    }

    @Test
    public void retransformedClassKeepsItsDefinitions() throws Exception {
        register();
        Loader loader = new Loader();
        Object obj = newFixture(loader);
        int calls = seen.size();
        List<Integer> ids = contexts();
        assertEquals("one per method", calls, ids.size());

        byte[] first = transform(loader, FIX, classFile(FIX));
        assertArrayEquals(first, transform(loader, FIX, classFile(FIX)));

        assertEquals("handler calls", calls, seen.size());
        assertEquals(ids, contexts());
        invoke(obj, "full");
        assertEquals(Collections.singletonList("ann"), events);
    }

    @Test
    public void sameClassNameInTwoLoadersGetsSeparateDefinitions() throws Exception {
        register();
        Loader l1 = new Loader(), l2 = new Loader();
        Object o1 = newFixture(l1);
        List<Integer> ids1 = contexts();
        Object o2 = newFixture(l2);

        assertEquals(2 * ids1.size(), contexts().size());
        assertEquals("two definitions per method", contexts().size(), definitions().size());
        invoke(o1, "full");
        invoke(o2, "full");
        assertEquals(2, events.size());
    }

    private HashSet<Object> definitions() throws Exception {
        HashSet<Object> ret = new HashSet<Object>();
        for (Integer id : contexts()) {
            ret.add(ctxById().get(id).getSpyDefinition());
        }
        return ret;
    }

    @Test
    public void bootstrapLoaderIsAccepted() throws Exception {
        register();

        byte[] first = transform(null, FIX, classFile(FIX));
        assertNotNull(first);
        assertArrayEquals(first, transform(null, FIX, classFile(FIX)));
    }

    @Test
    public void closedRegistrationLeavesNothingBehind() throws Exception {
        AutoCloseable registration = register();
        Loader loader = new Loader();
        Object obj = newFixture(loader);
        assertFalse(contexts().isEmpty());

        registration.close();

        assertEquals(Collections.emptyList(), contexts());
        assertTrue(ctxInstances().isEmpty());
        invoke(obj, "full");
        assertEquals("Probes that are still in the code do nothing", Collections.emptyList(), events);
        assertNull("no longer instrumented", transform(loader, FIX, classFile(FIX)));
        registration.close();
    }

    @Test
    public void registrationClosedWhileAClassIsReadLeavesNothingBehind() throws Exception {
        CountDownLatch inHandler = new CountDownLatch(1), closed = new CountDownLatch(1);
        AutoCloseable registration = spy.registerAnnotations(PKG, m -> {
            inHandler.countDown();
            try {
                assertTrue(closed.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return Collections.singletonList(spy.instance("ann").onEnter(event("ann")));
        });
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<Throwable>());
        Thread t = new Thread(() -> {
            try {
                transform(new Loader(), FIX, classFile(FIX));
            } catch (Throwable e) {
                failures.add(e);
            }
        });
        t.start();
        assertTrue(inHandler.await(10, TimeUnit.SECONDS));

        registration.close(); // returns although the handler still runs
        closed.countDown();
        t.join(10000);

        assertFalse(t.isAlive());
        assertEquals(Collections.emptyList(), failures);
        assertEquals(Collections.emptyList(), contexts());
        assertTrue(ctxInstances().isEmpty());
    }

    /** In a method of its own, so that no local variable keeps the loader. */
    private WeakReference<ClassLoader> loadAndDrop() throws Exception {
        Loader loader = new Loader();
        invoke(newFixture(loader), "full");
        return new WeakReference<ClassLoader>(loader);
    }

    @Test
    public void contextsOfACollectedLoaderAreRemoved() throws Exception {
        register();
        Loader live = new Loader();
        Object obj = newFixture(live);
        List<Integer> ids = contexts();
        WeakReference<ClassLoader> dropped = loadAndDrop();
        assertEquals(2 * ids.size(), contexts().size());

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while ((dropped.get() != null || contexts().size() > ids.size()) && System.nanoTime() < deadline) {
            System.gc();
            Thread.sleep(20);
            // any class passing through; the reference is enqueued a moment after it is cleared
            transform(live, TestClass1.class.getName(), classFile(TestClass1.class.getName()));
        }

        assertNull("loader is collected", dropped.get());
        assertEquals("contexts of the live loader", ids, contexts());
        assertEquals(ids.size(), ctxInstances().size());
        events.clear();
        invoke(obj, "full");
        assertEquals(Collections.singletonList("ann"), events);
    }
}
