/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Base of the executor tests of {@code spring/async}: the agent with the Module and the Prometheus output, the fakes
 * of Spring's executors (real JDK pools inside) loaded through the agent's transformer, collection cycles on demand.
 */
public abstract class ExecutorTestBase {

    static final String APP = "com.example.executorapp.ExecutorScenarios";

    protected static final Runnable NOTHING = () -> { };

    private static final String[] PREFIXES = {"org.springframework.scheduling.concurrent.",
        "org.springframework.core.task.", "com.example.executorapp."};

    protected final GaugeScrape scrape = new GaugeScrape();
    protected InstrumentFixture f;
    protected TransformingLoader app;
    private final List<Object> executors = new ArrayList<Object>();

    protected void start(String... props) {
        startWith("spring/async", props);
    }

    protected void startWith(String module, String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules(module, "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
    }

    @After
    public void stopAgent() throws Exception {
        for (Object e : executors) {
            app.call(APP, "shutdown", e);
        }
        executors.clear();
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    /** An initialized {@code ThreadPoolTaskExecutor}, core = max = {@code size}. */
    protected Object pool(String beanName, String prefix, int size, int queueCapacity) {
        return closed(app.call(APP, "pool", beanName, prefix, size, queueCapacity));
    }

    protected Object scheduler(String beanName) {
        return closed(app.call(APP, "scheduler", beanName));
    }

    private Object closed(Object executor) {
        executors.add(executor);
        return executor;
    }

    /** Gives the executor {@code count} tasks that wait for the latch; returns when {@code running} of them run. */
    protected void fill(Object executor, int count, int running, CountDownLatch release) throws Exception {
        CountDownLatch started = new CountDownLatch(running);
        for (int i = 0; i < count; i++) {
            app.call(APP, "execute", executor, (Runnable) () -> {
                started.countDown();
                try {
                    release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    /** Runs a call that must be rejected; the caller gets the very exception Spring threw. */
    protected void assertRejected(Runnable call) {
        try {
            call.run();
        } catch (RuntimeException e) {
            assertEquals("org.springframework.core.task.TaskRejectedException", e.getClass().getName());
            assertSame(app.call(APP, "lastRejection"), e);
            return;
        }
        fail("not rejected");
    }

    protected static String name(String executor) {
        return "executor_name=\"" + executor + "\"";
    }
}
