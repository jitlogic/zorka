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

import com.example.other.Library;
import com.jitlogic.zorka.annotations.Counter;
import com.jitlogic.zorka.embedded.fork.TestLauncher;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Has annotated methods in its main class, in another own class and in a library, all loaded before the start. Prints
 * their counters after the start and after two more retransformations.
 */
public final class AnnotatedApp {

    private static final String MAIN_METRIC = "app.main";
    private static final String OWN_METRIC = "app.own";

    /** Another own class. */
    private static final class Own {
        @Counter(OWN_METRIC)
        static void call() {
        }
    }

    /** Counts the retransformations of each class and changes nothing. */
    private static final class Noting implements ClassFileTransformer {
        private final Map<Class<?>, Integer> seen = new ConcurrentHashMap<Class<?>, Integer>();

        @Override
        public byte[] transform(ClassLoader loader, String className, Class<?> redefined, ProtectionDomain domain,
                                byte[] classFile) {
            if (redefined != null) {
                seen.merge(redefined, 1, Integer::sum);
            }
            return null;
        }
    }

    private static final Noting NOTING = new Noting();

    private AnnotatedApp() {
    }

    @Counter(MAIN_METRIC)
    private static void call() {
    }

    private static void callAll(int times) {
        for (int i = 0; i < times; i++) {
            call();
            Own.call();
            Library.call();
        }
    }

    public static void main(String[] args) throws Exception {
        callAll(1); // not counted
        TestLauncher.instrumentation().addTransformer(NOTING, true);

        App.say("reason", TestLauncher.start(TestLauncher.request()));
        callAll(2);
        sayState("after the start");

        TestLauncher.instrumentation().retransformClasses(AnnotatedApp.class, Own.class);
        callAll(3);
        sayState("after the second");

        App.say("asked the agent", AgentView.retransform(AgentView.embedded(),
                new HashSet<String>(Arrays.asList(AnnotatedApp.class.getName(), Own.class.getName()))));
        AgentView.awaitRetransformer(AgentView.embedded());
        callAll(4);
        sayState("after the third");
    }

    /** Prints the retransformations until now and the counters: main class, own class, library. */
    private static void sayState(String name) throws Exception {
        App.say("retransformed " + name, NOTING.seen.get(AnnotatedApp.class) + "," + NOTING.seen.get(Own.class) + ","
                + NOTING.seen.get(Library.class));
        Object agent = AgentView.embedded();
        App.say("counted " + name, AgentView.counter(agent, MAIN_METRIC) + "," + AgentView.counter(agent, OWN_METRIC)
                + "," + AgentView.counter(agent, Library.METRIC));
    }
}
