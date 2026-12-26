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
package com.example.embedded;

import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.metrics.CallCell;
import com.jitlogic.zorka.core.metrics.CounterCell;
import com.jitlogic.zorka.core.metrics.Series;
import com.jitlogic.zorka.core.metrics.StoredCall;
import com.jitlogic.zorka.core.metrics.StoredCounter;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.embedded.fork.TestLauncher;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * What the Agent of this JVM holds. Links to classes of the Runtime, so it may be loaded only after the start. Compiled
 * against the classes before shading: nothing with a type of slf4j in its signature can be called.
 */
final class AgentView {

    private AgentView() {
    }

    /** @return the {@code AgentInstance} of the Embedded Agent, null when it does not run */
    static Object embedded() throws Exception {
        Method agent = TestLauncher.embeddedAgent().getDeclaredMethod("agent");
        agent.setAccessible(true);
        return agent.invoke(null);
    }

    /** @return the {@code AgentInstance} behind the Probes of this JVM: that of a Standalone Agent, which hands it out nowhere */
    static Object standalone() throws Exception {
        Object submitter = field(MainSubmitter.class, null, "submitter");
        Object transformer = field(submitter.getClass(), submitter, "transformer");
        Object manager = field(transformer.getClass(), transformer, "moduleManager");
        return field(manager.getClass(), manager, "instance");
    }

    private static Object field(Class<?> type, Object object, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    /** Asks the retransformer of the Embedded Agent, which works in the background. @return its answer */
    static boolean retransform(Object agent, Set<String> classNames) {
        return ((AgentInstance) agent).getRetransformer().retransform(classNames);
    }

    /** Waits until the Embedded Agent has done the retransformations asked for before, the rest of the pass too. */
    static void awaitRetransformer(Object agent) throws Exception {
        Object deferred = ((AgentInstance) agent).getRetransformer();
        RealSpyRetransformer real = (RealSpyRetransformer) field(deferred.getClass(), deferred, "real");
        CountDownLatch done = new CountDownLatch(1);
        real.runInBackground(done::countDown); // on its only thread
        if (!done.await(60, TimeUnit.SECONDS)) {
            throw new IllegalStateException("the retransformer is not done");
        }
    }

    /** @return value of a declared counter without labels, null when the metric is not declared */
    static Long counter(Object agent, String metric) {
        StoredCounter counter = (StoredCounter) ((AgentInstance) agent).getMetricStore().find(metric);
        if (counter == null) {
            return null;
        }
        long sum = 0;
        for (Series<CounterCell> series : counter.series()) {
            sum += series.cell().value();
        }
        return sum;
    }

    /** @return number of calls of a declared call metric, null when the metric is not declared */
    static Long calls(Object agent, String metric) {
        StoredCall call = (StoredCall) ((AgentInstance) agent).getMetricStore().find(metric);
        if (call == null) {
            return null;
        }
        long sum = 0;
        for (Series<CallCell> series : call.series()) {
            sum += series.cell().count();
        }
        return sum;
    }

    /** @return the live threads of the Agent */
    static List<Thread> agentThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t instanceof AgentThread).collect(Collectors.toList());
    }

    /** @return true when the context class loader of the thread is this loader or a child of it */
    static boolean holds(Thread thread, ClassLoader loader) {
        for (ClassLoader l = thread.getContextClassLoader(); l != null; l = l.getParent()) {
            if (l == loader) {
                return true;
            }
        }
        return false;
    }
}
