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

import com.example.embedded.StartApp;
import com.example.embedded.ThreadsApp;
import com.example.extension.ThreadsCatalog;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** No thread of the Agent keeps the class loader of the application, whichever thread asked for it. */
public class EmbeddedThreadsIT {

    @Test
    public void afterAStartNoAgentThreadHasTheLoaderOfTheApplication() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("threads-start", StartApp.class).run();

        assertNoneWithTheLoaderOfTheApplication(run, "ZORKA-hiccup-meter", "ZORKA-threads");
        run.assertValue("reason", "null");
    }

    /** The start and the application's thread take turns at the lock of the Module Registry; both must come to an end. */
    @Test
    public void aModuleTriggerOnAnApplicationThreadDuringTheStart() throws Exception {
        String[] listed = {"threads/first", "threads/slow1", "threads/slow2", "threads/slow3", "threads/slow4",
                "threads/slow5", "threads/slow6", "threads/slow7", "threads/slow8", "threads/slow9", "threads/slow10",
                "threads/last"};
        EmbeddedFork.Run run = new EmbeddedFork("threads-trigger", ThreadsApp.class)
                .extension("threads", ThreadsCatalog.class)
                .property("zorka.modules", String.join(", ", listed))
                // Module jvm constructs a thread that nobody gives a context class loader
                .property("zorka.auto.com.example.embedded.Trigger", "jvm")
                .run();

        assertNoneWithTheLoaderOfTheApplication(run, "ZORKA-hiccup-meter", "ZORKA-scheduler-1", "ZORKA-threads");
        run.assertValue("reason", "null");
        run.assertValue("failure", "null");
        run.assertValue("start was running", "true");
        assertContains(run, "modules", listed);
        assertContains(run, "modules", "jvm", "threads/triggered");
        List<String> modules = list(run, "modules");
        assertTrue("created before the start came to the Modules\n" + run.diag,
                modules.indexOf("threads/first") < Math.min(modules.indexOf("jvm"), modules.indexOf("threads/triggered")));
    }

    /** @param expected names of threads that must be among those looked at */
    private static void assertNoneWithTheLoaderOfTheApplication(EmbeddedFork.Run run, String... expected) {
        run.assertValue("agent threads with the loader of the application", "[]");
        assertContains(run, "agent threads", expected);
    }

    private static void assertContains(EmbeddedFork.Run run, String name, String... expected) {
        List<String> found = list(run, name);
        assertTrue(name + ": not all of " + Arrays.toString(expected) + "\n" + run.diag,
                found.containsAll(Arrays.asList(expected)));
    }

    /** @return the elements of a printed list */
    private static List<String> list(EmbeddedFork.Run run, String name) {
        String value = run.value(name);
        return Arrays.asList(value.substring(1, value.length() - 1).split(", "));
    }
}
