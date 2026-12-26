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

import com.example.embedded.bridge.AppSide;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.bridge.ServiceFailures;
import org.junit.rules.ExternalResource;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * A {@link Bridge} with a registry of its own for each test, the application's side in a class loader with parent null,
 * and what was logged and counted meanwhile. The log keeps no exception, as one of the application holds its loader.
 */
final class BridgeFixture extends ExternalResource {

    /** Stands in for the acceptors of {@code spans} and {@code traces}: calls the active consumer, failures are reported. */
    static final class TestAcceptor implements Acceptor<TestAcceptor.Registered> {

        static final class Registered {
            final Object service;
            final ServiceFailures failures;

            Registered(Object service, ServiceFailures failures) {
                this.service = service;
                this.failures = failures;
            }

            /** Calls the service, which is a {@code Consumer} then, as the Agent calls the application. */
            @SuppressWarnings("unchecked")
            void call(Object argument) {
                try {
                    ((Consumer<Object>) service).accept(argument);
                } catch (Throwable e) {
                    failures.failed(e);
                }
            }
        }

        /** {@code +<service>} for each activate and {@code -<service>} for each deactivate, for services that are texts. */
        final List<String> events = new ArrayList<String>();
        volatile Registered active;
        /** What {@code unpack} throws, null to accept. */
        RuntimeException refusal;
        boolean unpacksToNull;
        RuntimeException activateFailure;
        RuntimeException deactivateFailure;

        @Override
        public Registered unpack(Object service, ServiceFailures failures) {
            if (refusal != null) {
                throw refusal;
            }
            return unpacksToNull ? null : new Registered(service, failures);
        }

        @Override
        public void activate(Registered consumer) {
            record("+", consumer);
            if (activateFailure != null) {
                throw activateFailure;
            }
            active = consumer;
        }

        @Override
        public void deactivate(Registered consumer) {
            record("-", consumer);
            active = null;
            if (deactivateFailure != null) {
                throw deactivateFailure;
            }
        }

        private void record(String event, Registered consumer) {
            if (consumer.service instanceof String) {
                events.add(event + consumer.service + (consumer.failures.isClosed() ? " (closed)" : ""));
            }
        }
    }

    final ServiceRegistry registry = new ServiceRegistry();
    final TestAcceptor acceptor = new TestAcceptor();

    private final List<String> lines = new ArrayList<String>();
    private ZorkaTrapper previous;
    private long errors;

    @Override
    protected void before() {
        Properties levels = new Properties();
        levels.setProperty("log", "DEBUG");
        ZorkaLoggerFactory.getInstance().configure(levels);
        previous = ZorkaLoggerFactory.getInstance().swapTrapper((level, tag, msg, e, args) -> {
            synchronized (lines) {
                lines.add(level + " " + msg + (e != null ? " [with stack trace]" : ""));
            }
        });
        synchronized (lines) {
            lines.clear(); // the swap replays the lines the old trapper held
        }
        errors = AgentDiagnostics.get(AgentDiagnostics.BRIDGE_ERRORS);
    }

    @Override
    protected void after() {
        Bridge.open(null);
        ZorkaLoggerFactory.getInstance().swapTrapper(previous);
        ZorkaLoggerFactory.getInstance().configure(new Properties());
    }

    /** @return the lines of this level, those with an exception end with {@code [with stack trace]} */
    List<String> lines(ZorkaLogLevel level) {
        List<String> found = new ArrayList<String>();
        synchronized (lines) {
            for (String line : lines) {
                if (line.startsWith(level + " ")) {
                    found.add(line);
                }
            }
        }
        return found;
    }

    /** @return how much {@code BridgeErrors} rose in this test */
    long errors() {
        return AgentDiagnostics.get(AgentDiagnostics.BRIDGE_ERRORS) - errors;
    }

    /** @return an {@code AppSide} in a class loader of its own, which finds nothing but the JDK and the test classes */
    static BiFunction<String, Object, Object> newAppSide() throws Exception {
        return newAppSide(AppSide.class);
    }

    /** As {@link #newAppSide()}, for a class like {@code AppSide}. */
    @SuppressWarnings("unchecked")
    static BiFunction<String, Object, Object> newAppSide(Class<?> side) throws Exception {
        URL classes = side.getProtectionDomain().getCodeSource().getLocation();
        ClassLoader loader = new URLClassLoader(new URL[] {classes}, null);
        return (BiFunction<String, Object, Object>) loader.loadClass(side.getName())
                .getConstructor(Class.class).newInstance(Bridge.class);
    }

    /** @return whether the object is collected within 10 s */
    static boolean gone(WeakReference<?> ref) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (ref.get() != null && System.nanoTime() < deadline) {
            System.gc();
            Thread.sleep(20);
        }
        return ref.get() == null;
    }
}
