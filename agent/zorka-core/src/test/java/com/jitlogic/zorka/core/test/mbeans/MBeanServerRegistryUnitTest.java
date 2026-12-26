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
package com.jitlogic.zorka.core.test.mbeans;

import com.jitlogic.zorka.core.mbeans.MBeanServerRegistry;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.management.MBeanServer;
import javax.management.MBeanServerFactory;
import javax.management.ObjectName;

import static org.junit.Assert.*;

/** Attributes asked for by several threads, before and while their MBean server arrives. */
public class MBeanServerRegistryUnitTest {

    private static final String BEAN = "zorka:type=Test";

    private static final int THREADS = 4;

    private static final int ROUNDS = 200;

    private static final int ATTRIBUTES = 20;

    /** What one of several threads does. */
    private interface Action {
        void run(int thread) throws Exception;
    }

    @Test(timeout = 60000)
    public void attributesDeferredBySeveralThreadsAreAllRegistered() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            MBeanServerRegistry registry = new MBeanServerRegistry();
            together(thread -> {
                for (int i = 0; i < ATTRIBUTES; i++) {
                    register(registry, thread, i);
                }
            });

            MBeanServer server = MBeanServerFactory.newMBeanServer();
            registry.register("java", server, null);

            assertAllRegistered(server);
        }
    }

    @Test(timeout = 60000)
    public void attributesDeferredWhileTheirServerArrivesAreAllRegistered() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            MBeanServerRegistry registry = new MBeanServerRegistry();
            MBeanServer server = MBeanServerFactory.newMBeanServer();

            together(thread -> {
                for (int i = 0; i < ATTRIBUTES; i++) {
                    if (thread == 0 && i == ATTRIBUTES / 2) {
                        registry.register("java", server, null);
                    }
                    register(registry, thread, i);
                }
            });

            assertAllRegistered(server);
        }
    }

    @Test(timeout = 60000)
    public void anAttributeDeferredBySeveralThreadsIsOneObject() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            MBeanServerRegistry registry = new MBeanServerRegistry();
            Set<Object> found = Collections.synchronizedSet(
                    Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()));

            together(thread -> found.add(registry.getOrRegister("java", BEAN, "a", new Object())));

            assertEquals("objects of one attribute in round " + round, 1, found.size());
        }
    }

    /** The MBean server is called without a lock: it may load a class whose Module waits for another thread. */
    @Test(timeout = 60000)
    public void anotherThreadUsesTheBeanWhileItsDeferredAttributeIsRegistered() throws Exception {
        MBeanServer server = MBeanServerFactory.newMBeanServer();
        MBeanServerRegistry registry = new MBeanServerRegistry();
        registry.getOrRegister("java", BEAN, "deferred", "first");

        Thread other = new Thread(() -> {
            registry.getOrRegister("later", BEAN, "a", "deferred meanwhile");
            registry.getOrRegister("java", BEAN, "other", "second");
        });
        other.setDaemon(true);
        AtomicBoolean ended = new AtomicBoolean();

        registry.register("java", beforeFirstRegistration(server, () -> {
            other.start();
            other.join(5000);
            ended.set(!other.isAlive());
            return null;
        }), null);

        assertTrue("the other thread waited for the registration", ended.get());
        assertEquals("first", server.getAttribute(new ObjectName(BEAN), "deferred"));
        assertEquals("second", server.getAttribute(new ObjectName(BEAN), "other"));
    }

    private static void register(MBeanServerRegistry registry, int thread, int i) {
        registry.getOrRegister("java", BEAN, "a" + thread + "." + i, "v" + thread + "." + i);
    }

    /** All attributes of all threads are on the server. */
    private static void assertAllRegistered(MBeanServer server) throws Exception {
        for (int thread = 0; thread < THREADS; thread++) {
            for (int i = 0; i < ATTRIBUTES; i++) {
                assertEquals("v" + thread + "." + i,
                        server.getAttribute(new ObjectName(BEAN), "a" + thread + "." + i));
            }
        }
    }

    /** @return the server, with an action that runs before its first MBean is registered */
    private static MBeanServer beforeFirstRegistration(MBeanServer server, Callable<?> action) {
        AtomicBoolean first = new AtomicBoolean(true);
        return (MBeanServer) Proxy.newProxyInstance(MBeanServerRegistryUnitTest.class.getClassLoader(),
                new Class<?>[] {MBeanServer.class}, (proxy, method, args) -> {
                    if (method.getName().equals("registerMBean") && first.getAndSet(false)) {
                        action.call();
                    }
                    try {
                        return method.invoke(server, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    /** Runs the action in several threads that begin at the same time; throws what one of them throws. */
    private static void together(Action action) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(THREADS);
        try {
            CyclicBarrier begin = new CyclicBarrier(THREADS);
            List<Future<?>> results = new ArrayList<Future<?>>();
            for (int i = 0; i < THREADS; i++) {
                int thread = i;
                results.add(threads.submit(() -> {
                    begin.await();
                    action.run(thread);
                    return null;
                }));
            }
            for (Future<?> result : results) {
                result.get();
            }
        } finally {
            threads.shutdownNow();
        }
    }
}
