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

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.Callable;

import javax.management.ObjectName;

/** What the applications share. Loads classes that link to the Agent only in the methods for after the start. */
public final class App {

    /** Start of every line that an application prints. */
    public static final String PREFIX = "app: ";

    private App() {
    }

    static void say(String name, Object value) {
        System.out.println(PREFIX + name + "=" + value);
    }

    /** Prints how often the Embedded Agent registered and removed a transformer. */
    static void sayTransformers() {
        say("transformers added", TestLauncher.added());
        say("transformers removed", TestLauncher.removed());
    }

    /** @return names of the loaded classes with this prefix in this loader, null for the bootstrap loader */
    static List<String> loaded(String prefix, ClassLoader loader) {
        List<String> names = new ArrayList<String>();
        for (Class<?> c : TestLauncher.instrumentation().getAllLoadedClasses()) {
            if (c.getClassLoader() == loader && c.getName().startsWith(prefix)) {
                names.add(c.getName());
            }
        }
        return names;
    }

    /** Calls the counted method and prints the value of its metric in the Agent. Only after the start. */
    static void sayCounted(Object agent, int calls) {
        say("counted", count(agent, calls));
    }

    /** Calls the counted method. @return the value of its metric afterwards, null without that metric */
    static Long count(Object agent, int calls) {
        for (int i = 0; i < calls; i++) {
            Counted.call();
        }
        return AgentView.counter(agent, Counted.METRIC);
    }

    /**
     * Prints the names of the Agent's threads, and those that hold the application's class loader or a child of it. Only
     * after the start.
     */
    static void sayAgentThreads(ClassLoader application) {
        List<String> names = new ArrayList<String>();
        List<String> holding = new ArrayList<String>();
        for (Thread t : AgentView.agentThreads()) {
            names.add(t.getName());
            if (AgentView.holds(t, application)) {
                holding.add(t.getName() + " with " + t.getContextClassLoader());
            }
        }
        Collections.sort(names);
        Collections.sort(holding);
        say("agent threads", names);
        say("agent threads with the loader of the application", holding);
    }

    /** Prints the answer of a start that is expected to be refused, between two lines: nothing else may be there. */
    static void sayRefusedStart(Callable<String> start) {
        say("refused start begins", "");
        Object answer;
        try {
            answer = start.call();
        } catch (Exception e) {
            answer = e;
        }
        say("refused start", answer);
    }

    /** Prints the names of the MBeans that only the Standalone Agent has. */
    static void sayZorkaControl() throws Exception {
        say("ZorkaControl", ManagementFactory.getPlatformMBeanServer()
                .queryNames(new ObjectName("zorka:type=ZorkaControl,*"), null));
    }

    /** @return number of live threads of this name; one that has been told to end gets 10 s */
    static long threads(String name) throws InterruptedException {
        long found = 0;
        for (int i = 0; i < 100; i++) {
            found = Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals(name)).count();
            if (found == 0) {
                break;
            }
            Thread.sleep(100);
        }
        return found;
    }

    /** @return the open sockets of this process, null where {@code /proc} does not tell */
    static TreeSet<String> sockets() {
        File[] links = new File("/proc/self/fd").listFiles();
        if (links == null) {
            return null;
        }
        TreeSet<String> sockets = new TreeSet<String>();
        for (File link : links) {
            try {
                String target = Files.readSymbolicLink(link.toPath()).toString();
                if (target.startsWith("socket:")) {
                    sockets.add(target);
                }
            } catch (IOException e) {
                // closed meanwhile, as that of the listing itself
            }
        }
        return sockets;
    }
}
