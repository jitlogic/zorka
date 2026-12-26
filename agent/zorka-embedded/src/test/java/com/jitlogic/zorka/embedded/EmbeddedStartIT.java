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

import com.example.embedded.NoStartApp;
import com.example.embedded.StartApp;
import org.junit.Test;

import java.io.File;
import java.util.Collections;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/** The packaged Runtime starts in a running application, with the bootstrap search only. */
public class EmbeddedStartIT {

    private static final String TIME = "\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d ";

    private static final Pattern START_LINE = Pattern.compile(TIME + "INFO zorka Zorka \\d\\S* started in \\d+ ms\\."
            + " Traces to: none\\. Metrics to: none\\.");

    @Test
    public void withoutAStartTheLauncherChangesNothing() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("no-start", NoStartApp.class).run();

        run.assertValue("transformers added", "0");
        run.assertValue("zorka classes", "[]");
        assertEquals(run.diag, Collections.emptyList(), run.zorkaLines());
    }

    @Test
    public void withOnlyZorkaOnItInstrumentsAndOpensNothing() throws Exception {
        boolean proc = new File("/proc/self/fd").isDirectory();
        EmbeddedFork fork = new EmbeddedFork("only-zorka", StartApp.class).appArgs(proc ? "sockets" : "no-sockets");

        EmbeddedFork.Run run = fork.run();

        run.assertValue("loaded before", "[com.example.embedded.App, com.example.embedded.StartApp]");
        assertStarted(run);
        run.assertValue("transformers added", "1");
        run.assertValue("transformers removed", "0");
        run.assertValue("counted", "3");
        run.assertValue("ZorkaControl", "[]");
        assertEquals("files left\n" + run.diag, Collections.emptyList(), run.files);
        assertEquals("lines of Zorka\n" + run.diag, 1, run.zorkaLines().size());
        assertTrue(run.diag, START_LINE.matcher(run.zorkaLines().get(0)).matches());
        if (proc) {
            run.assertValue("sockets", "[]");
        }
    }

    @Test
    public void theLevelOfTheLogDoesNotChangeTheStartLine() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("log-info", StartApp.class).property("zorka.log", "INFO").run();

        assertStarted(run);
        assertEquals("start lines\n" + run.diag, 1, count(run, START_LINE));
        assertTrue("no line of the log\n" + run.diag, run.zorkaLines().stream()
                .anyMatch(l -> l.contains(" INFO AgentConfig Starting ZORKA agent ")));
    }

    /** With this setting a Standalone Agent has the MBean, see {@link EmbeddedGuardIT}. */
    @Test
    public void thereIsNoZorkaControlOnTheKnownMBeanServerEither() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("mbean-server", StartApp.class)
                .property("zorka.mbs.autoregister", "true").run();

        assertStarted(run);
        run.assertValue("ZorkaControl", "[]");
    }

    @Test
    public void aRefusedSettingIsNamedOnceWhateverTheLevelOfTheLog() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("refused-setting", StartApp.class)
                .property("zorka.home.dir", "/opt/zorka").property("zorka.log", "ERROR").run();

        assertStarted(run);
        assertEquals(run.diag, 2, run.zorkaLines().size());
        assertTrue(run.diag, run.zorkaLines().get(0).matches(
                TIME + "WARN zorka zorka\\.home\\.dir is a setting of the standalone agent and is ignored\\."));
        assertTrue(run.diag, START_LINE.matcher(run.zorkaLines().get(1)).matches());
    }

    @Test
    public void withoutSpyItStartsAndInstrumentsNothing() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("spy-off", StartApp.class).property("zorka.spy", "false").run();

        assertStarted(run);
        run.assertValue("transformers added", "0");
        run.assertValue("counted", "null");
        assertEquals("start lines\n" + run.diag, 1, count(run, START_LINE));
    }

    private static void assertStarted(EmbeddedFork.Run run) {
        run.assertValue("reason", "null");
        run.assertValue("agent", "true");
    }

    private static long count(EmbeddedFork.Run run, Pattern line) {
        return run.zorkaLines().stream().filter(l -> line.matcher(l).matches()).count();
    }
}
