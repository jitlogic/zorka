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
package com.jitlogic.zorka.embedded.fork;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarFile;

/**
 * The launcher of the forked JVMs, in the place of the one of the Spring packaging: {@code premain} only keeps the
 * {@code Instrumentation} and creates the thread {@code ZORKA-starter}; the application starts the Agent later. In the
 * system loader; JDK types only, the classes of the Runtime are reached by reflection.
 */
public final class TestLauncher {

    /** Key of the settings file: path of the Runtime jar. All others are {@code <request key>[/<map key>]}. */
    public static final String RUNTIME = "runtime";

    private static final BlockingQueue<Runnable> WORK = new LinkedBlockingQueue<Runnable>();

    private static final Properties SETTINGS = new Properties();

    private static final AtomicInteger ADDED = new AtomicInteger();

    private static final AtomicInteger REMOVED = new AtomicInteger();

    private static volatile Instrumentation instrumentation;

    private static volatile Runnable afterAddTransformer;

    private static JarFile runtime;

    private TestLauncher() {
    }

    /** @param settings file with the path of the Runtime and the start request, written by {@code EmbeddedFork} */
    public static void premain(String settings, Instrumentation inst) throws Exception {
        try (InputStream in = new FileInputStream(settings)) {
            SETTINGS.load(in);
        }
        instrumentation = inst;
        Thread starter = new Thread(() -> {
            try {
                while (true) {
                    WORK.take().run();
                }
            } catch (InterruptedException e) {
                // nobody interrupts it
            }
        }, "ZORKA-starter");
        starter.setDaemon(true);
        starter.start();
    }

    /** The real one: calls on it are not counted. */
    public static Instrumentation instrumentation() {
        return instrumentation;
    }

    /** @return calls of {@code addTransformer} by the Embedded Agent */
    public static int added() {
        return ADDED.get();
    }

    /** @return calls of {@code removeTransformer} by the Embedded Agent that removed one */
    public static int removed() {
        return REMOVED.get();
    }

    /** Runs the action each time the Embedded Agent has registered a transformer; what it throws, the Agent gets. */
    public static void afterAddTransformer(Runnable action) {
        afterAddTransformer = action;
    }

    /** @return a new start request with the settings of the test, without {@code resources} */
    public static Map<String, Object> request() {
        Map<String, Object> request = new HashMap<String, Object>();
        request.put("properties", new HashMap<String, String>());
        for (String name : SETTINGS.stringPropertyNames()) {
            String value = SETTINGS.getProperty(name);
            int slash = name.indexOf('/');
            if (slash >= 0) {
                @SuppressWarnings("unchecked")
                Map<String, String> map = (Map<String, String>) request.computeIfAbsent(name.substring(0, slash),
                        k -> new HashMap<String, String>());
                map.put(name.substring(slash + 1), value);
            } else if (name.equals("ownPaths") || name.equals("expected")) {
                request.put(name, new LinkedHashSet<String>(Arrays.asList(value.split(","))));
            } else if (name.equals("protocol")) {
                request.put(name, Integer.valueOf(value));
            } else if (!name.equals(RUNTIME)) {
                request.put(name, value);
            }
        }
        return request;
    }

    /**
     * Starts the Agent on {@code ZORKA-starter} and waits.
     *
     * @param request a request without {@code resources} gets the open Runtime
     * @return what {@code EmbeddedAgent.start} returned
     */
    public static String start(Map<String, Object> request) throws Exception {
        FutureTask<String> task = new FutureTask<String>(startCall(request));
        WORK.put(task);
        return task.get();
    }

    /** As {@link #start}, on the calling thread: for a start beside another one. */
    public static String startHere(Map<String, Object> request) throws Exception {
        return startCall(request).call();
    }

    private static Callable<String> startCall(Map<String, Object> request) throws Exception {
        JarFile jar = openRuntime();
        if (!request.containsKey("resources")) {
            request.put("resources", jar);
        }
        return () -> (String) embeddedAgent().getMethod("start", Instrumentation.class, Map.class)
                .invoke(null, counted(), request);
    }

    private static synchronized JarFile openRuntime() throws Exception {
        if (runtime == null) {
            runtime = new JarFile(new File(SETTINGS.getProperty(RUNTIME)));
            instrumentation.appendToBootstrapClassLoaderSearch(runtime);
        }
        return runtime;
    }

    /** @return the class of the Runtime, after the first start */
    public static Class<?> embeddedAgent() throws ClassNotFoundException {
        return Class.forName("com.jitlogic.zorka.embedded.EmbeddedAgent", true, null);
    }

    /** Passes all calls on and counts those about transformers. */
    private static Instrumentation counted() {
        return (Instrumentation) Proxy.newProxyInstance(TestLauncher.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class}, (proxy, method, args) -> {
                    Object result;
                    try {
                        result = method.invoke(instrumentation, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (method.getName().equals("addTransformer")) {
                        ADDED.incrementAndGet();
                        Runnable action = afterAddTransformer;
                        if (action != null) {
                            action.run();
                        }
                    } else if (method.getName().equals("removeTransformer") && Boolean.TRUE.equals(result)) {
                        REMOVED.incrementAndGet();
                    }
                    return result;
                });
    }
}
