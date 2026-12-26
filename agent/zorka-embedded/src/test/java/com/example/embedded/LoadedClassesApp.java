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

import com.jitlogic.zorka.embedded.fork.TestLauncher;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Loads classes, starts the Agent and prints which class was retransformed on which thread, in the order of the JVM.
 * Arguments: number of the classes {@code <GENERATED><i>}, time in milliseconds that each retransformation takes, names
 * of further classes to load.
 */
public final class LoadedClassesApp {

    /** Start of the names of the generated classes. */
    public static final String GENERATED = "com.example.generated.C";

    /** Name of the metric for the calls of the generated classes that are annotated. */
    public static final String METRIC = "app.generated";

    /** {@code <thread> <class>} for each class in each call of the JVM. */
    private static final List<String> NOTES = Collections.synchronizedList(new ArrayList<String>());

    /** Changes nothing. */
    private static final class Noting implements ClassFileTransformer {
        private final long sleepMs;

        Noting(long sleepMs) {
            this.sleepMs = sleepMs;
        }

        @Override
        public byte[] transform(ClassLoader loader, String className, Class<?> redefined, ProtectionDomain domain,
                                byte[] classFile) {
            if (redefined != null) {
                NOTES.add(Thread.currentThread().getName() + " " + redefined.getName());
                try {
                    Thread.sleep(sleepMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return null;
        }
    }

    private LoadedClassesApp() {
    }

    public static void main(String[] args) throws Exception {
        int count = Integer.parseInt(args[0]);
        List<String> names = new ArrayList<String>();
        for (int i = 0; i < count; i++) {
            names.add(GENERATED + i);
        }
        for (int i = 2; i < args.length; i++) {
            names.add(args[i]);
        }
        for (String name : names) {
            Class.forName(name, false, LoadedClassesApp.class.getClassLoader());
        }
        Logger log = LoggerFactory.getLogger(LoadedClassesApp.class);
        log.info("before the start");
        new URL("http://localhost/").openConnection(); // does not connect
        TestLauncher.instrumentation().addTransformer(new Noting(Long.parseLong(args[1])), true);

        String reason = TestLauncher.start(TestLauncher.request());
        String[] atReturn = NOTES.toArray(new String[0]);

        App.say("reason", reason);
        App.say("retransformed at return", String.join(",", atReturn));
        log.info("after the start");
        App.say("log events", AgentView.counter(AgentView.embedded(), "logging.events"));
        request();
        App.say("http requests", AgentView.calls(AgentView.embedded(), "http.client.request.duration"));
        for (int i = 0; i < 600 && !allNoted(names); i++) {
            Thread.sleep(100);
        }
        App.say("retransformed", String.join(",", NOTES.toArray(new String[0])));
        AgentView.awaitRetransformer(AgentView.embedded()); // a class is noted before it changes
        for (String name : names.subList(0, count)) {
            Class.forName(name).getMethod("call").invoke(null);
        }
        App.say("counted", AgentView.counter(AgentView.embedded(), METRIC));
    }

    private static boolean allNoted(List<String> names) {
        List<String> noted = new ArrayList<String>();
        for (String note : NOTES.toArray(new String[0])) {
            noted.add(note.substring(note.indexOf(' ') + 1));
        }
        return noted.containsAll(names);
    }

    /** One request by {@code HttpURLConnection} to a server of this JVM. */
    private static void request() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write(new byte[] {'o', 'k'});
            exchange.close();
        });
        server.start();
        try {
            URL url = new URL("http", server.getAddress().getAddress().getHostAddress(), server.getAddress().getPort(), "/");
            try (InputStream in = url.openConnection().getInputStream()) {
                while (in.read() >= 0) {
                    // to its end
                }
            }
        } finally {
            server.stop(0);
        }
    }
}
