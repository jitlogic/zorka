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

import com.jitlogic.zorka.core.spy.PatternMatcherSet;
import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.core.spy.SpyMatcherSet;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

/** Requests before, during and after the opening, over a real retransformer in a JVM that the test drives. */
public class DeferredRetransformerUnitTest extends ZorkaFixture {

    private static final List<DeferredRetransformer.Request> NONE = Collections.emptyList();

    private static class A {
    }

    private static class B {
    }

    private static class C {
    }

    private final FakeInstrumentation jvm = new FakeInstrumentation();
    private RealSpyRetransformer real;
    private DeferredRetransformer deferred;

    @Before
    public void create() {
        jvm.loaded.addAll(Arrays.<Class<?>>asList(A.class, B.class, C.class));
        real = new RealSpyRetransformer(jvm.instrumentation, config);
        deferred = new DeferredRetransformer(real);
    }

    /** Waits for the background tasks, and for those that they submitted. */
    private void settle() throws Exception {
        for (int i = 0; i < 3; i++) {
            CountDownLatch done = new CountDownLatch(1);
            real.runInBackground(done::countDown);
            assertTrue("the background is not done", done.await(30, TimeUnit.SECONDS));
        }
    }

    private static Set<String> name(Class<?> type) {
        return new HashSet<String>(Collections.singleton(type.getName()));
    }

    private static SpyMatcherSet matching(Class<?> type) {
        return new PatternMatcherSet(SpyMatcher.fromString(type.getName()));
    }

    private static List<String> names(Class<?>... types) {
        List<String> names = new ArrayList<String>();
        for (Class<?> type : types) {
            names.add(type.getName());
        }
        return names;
    }

    private List<String> retransformed() {
        return new ArrayList<String>(jvm.retransformed);
    }

    @Test
    public void untilItIsOpenedRequestsAreCollectedAndThenCarriedOutInTheirOrder() throws Exception {
        assertTrue(deferred.retransform(name(C.class)));
        assertTrue(deferred.retransform(null, matching(A.class), true));
        assertTrue(deferred.retransform(matching(B.class), matching(C.class), false));
        settle();
        assertEquals(names(), retransformed());

        deferred.open(NONE);

        settle();
        assertEquals(names(C.class, A.class, B.class, C.class), retransformed());
    }

    @Test
    public void meanwhileItAnswersAsTheRealOne() {
        assertTrue(deferred.isEnabled());
        assertArrayEquals(new Class<?>[] {A.class, B.class, C.class}, deferred.getAllLoadedClasses());
        assertFalse(new DeferredRetransformer(new RealSpyRetransformer(null, config)).isEnabled());
    }

    @Test
    public void onlyTheRequestsByDefinitionAreTaken() throws Exception {
        SpyMatcherSet before = matching(A.class);
        SpyMatcherSet after = matching(B.class);
        deferred.retransform(name(B.class));
        deferred.retransform(before, after, true);
        deferred.retransform(null, matching(C.class), false);

        List<DeferredRetransformer.Request> taken = deferred.takeDefinitions();

        assertEquals(1, taken.size());
        assertSame(before, taken.get(0).oldSet);
        assertSame(after, taken.get(0).newSet);
        assertEquals("taken twice", NONE, deferred.takeDefinitions());
        deferred.open(NONE);
        settle();
        assertEquals(names(B.class, C.class), retransformed());
    }

    @Test
    public void requestsGivenBackAreCarriedOutFirst() throws Exception {
        deferred.retransform(name(B.class));
        deferred.retransform(null, matching(A.class), true);

        deferred.open(deferred.takeDefinitions());

        settle();
        assertEquals(names(A.class, B.class), retransformed());
    }

    @Test
    public void onceOpenItPassesEveryCallAndItsAnswerThrough() throws Exception {
        deferred.open(NONE);

        assertFalse("nothing to do", deferred.retransform(name(String.class)));
        assertFalse("nothing to do", deferred.retransform(null, matching(String.class), true));
        assertTrue(deferred.retransform(name(A.class)));
        assertTrue(deferred.retransform(null, matching(B.class), true));
        deferred.retransformWhenLoaded(name(C.class), c -> true);
        settle();
        assertEquals(names(A.class, B.class, C.class), retransformed());
    }

    /** The transformer still adds names after its call. */
    @Test
    public void namesAddedToTheSetWhileItWaitsAreRetransformedToo() throws Exception {
        Set<String> names = ConcurrentHashMap.newKeySet();
        deferred.retransformWhenLoaded(names, c -> c != B.class);
        names.addAll(names(A.class, B.class, C.class));

        deferred.open(NONE);

        settle();
        assertEquals(names(A.class, C.class), retransformed());
    }

    /** Notes each search for class names, and finds none: a retransformed class would cost 100 ms of waiting. */
    private static final class NotedNames extends HashSet<String> {
        private final String id;
        private final Queue<String> searched;

        NotedNames(String id, Queue<String> searched) {
            this.id = id;
            this.searched = searched;
        }

        @Override
        public boolean contains(Object name) {
            if (name.equals(A.class.getName())) {
                searched.add(id);
            }
            return false;
        }
    }

    @Test(timeout = 60000)
    public void requestsOfSeveralThreadsWhileItOpensAreCarriedOutOnceEach() throws Exception {
        Queue<String> searched = new ConcurrentLinkedQueue<String>();
        AtomicBoolean opened = new AtomicBoolean();
        CountDownLatch begun = new CountDownLatch(4);
        List<Thread> threads = new ArrayList<Thread>();
        Queue<String> asked = new ConcurrentLinkedQueue<String>();
        for (int t = 0; t < 4; t++) {
            String thread = "t" + t + ".";
            threads.add(new Thread(() -> {
                int last = Integer.MAX_VALUE;
                for (int i = 0; i < last; i++) {
                    if (last == Integer.MAX_VALUE && opened.get()) {
                        last = i + 100;
                    }
                    asked.add(thread + i);
                    deferred.retransform(new NotedNames(thread + i, searched));
                    if (i == 100) {
                        begun.countDown();
                    }
                }
            }));
        }
        threads.forEach(Thread::start);
        begun.await();

        deferred.open(NONE);
        opened.set(true);

        for (Thread thread : threads) {
            thread.join();
        }
        settle();
        List<String> expected = new ArrayList<String>(asked);
        List<String> found = new ArrayList<String>(searched);
        Collections.sort(expected);
        Collections.sort(found);
        assertEquals(expected, found);
    }

    /**
     * A scan may load classes and then wait for the lock of the Module Registry, whose holder may be making a request:
     * a scan under the lock of the retransformer would never end.
     */
    @Test(timeout = 60000)
    public void aCollectedScanMayWaitForAThreadThatMakesARequest() throws Exception {
        deferred.retransform(name(A.class));
        AtomicBoolean answered = new AtomicBoolean();
        jvm.onNextScan = () -> {
            Thread other = new Thread(() -> deferred.retransform(name(B.class)));
            other.start();
            try {
                other.join(10000);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            answered.set(!other.isAlive());
        };

        deferred.open(NONE);

        settle();
        assertTrue("the other thread still waits for the lock", answered.get());
        assertEquals(new HashSet<String>(names(A.class, B.class)), new HashSet<String>(retransformed()));
    }
}
