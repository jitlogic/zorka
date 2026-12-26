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

import com.example.extension.ThreadsCatalog;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.embedded.fork.TestLauncher;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts the Agent on one thread; while Modules are being created, another one loads a class with a Module Trigger. Of
 * the Extension it uses constants only, which the compiler copies: its classes are not on the application's class path.
 */
public final class ThreadsApp {

    private static final AtomicReference<Throwable> FAILURE = new AtomicReference<Throwable>();

    private static volatile boolean returned;

    private static volatile String reason;

    private static volatile boolean startWasRunning;

    private ThreadsApp() {
    }

    /** What a thread of the application does. */
    private interface Action {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        ClassLoader application = ThreadsApp.class.getClassLoader();
        CountDownLatch entered = latch(ThreadsCatalog.ENTERED);
        CountDownLatch loading = latch(ThreadsCatalog.LOADING);
        CountDownLatch ran = latch(ThreadsCatalog.RAN);

        Thread starting = thread("app-starting", () -> {
            try {
                reason = TestLauncher.start(TestLauncher.request());
            } finally {
                returned = true;
                entered.countDown(); // a start that failed before the first Module is not waited for
            }
        });
        Thread triggering = thread("app-triggering", () -> {
            entered.await();
            startWasRunning = !returned;
            loading.countDown();
            Class.forName("com.example.embedded.Triggering", true, application);
        });
        // as that of a web application, below the loader that the Agent must not keep either
        triggering.setContextClassLoader(new URLClassLoader(new URL[0], application));
        starting.start();
        triggering.start();

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        for (Thread t : new Thread[] {starting, triggering}) {
            TimeUnit.NANOSECONDS.timedJoin(t, deadline - System.nanoTime());
        }
        App.say("reason", reason);
        App.say("failure", FAILURE.get());
        App.say("start was running", startWasRunning);
        if (starting.isAlive() || triggering.isAlive()) {
            giveUp("the threads did not end within 30 s");
        }
        if (reason != null || FAILURE.get() != null) {
            giveUp("the start or the load of the class failed");
        }
        if (!ran.await(10, TimeUnit.SECONDS)) {
            giveUp("the task of the triggered Module did not run within 10 s");
        }
        sayAgent(application);
    }

    private static CountDownLatch latch(String name) {
        CountDownLatch latch = new CountDownLatch(1);
        System.getProperties().put(name, latch);
        return latch;
    }

    private static Thread thread(String name, Action action) {
        Thread thread = new Thread(() -> {
            try {
                action.run();
            } catch (Throwable e) {
                FAILURE.compareAndSet(null, e);
            }
        }, name);
        thread.setDaemon(true);
        return thread;
    }

    /** Links to classes of the Agent. */
    private static void sayAgent(ClassLoader application) throws Exception {
        App.say("modules", ((AgentInstance) AgentView.embedded()).getModuleManager().registry().ids());
        App.sayAgentThreads(application);
    }

    /** Ends the JVM with an exit code that fails the test, whatever its threads hold. */
    private static void giveUp(String why) {
        System.out.println(why);
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            System.out.println(e.getKey() + " " + e.getKey().getState());
            for (StackTraceElement frame : e.getValue()) {
                System.out.println("    at " + frame);
            }
        }
        System.out.flush();
        Runtime.getRuntime().halt(3);
    }
}
