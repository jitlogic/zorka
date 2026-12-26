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

import com.example.embedded.BrokenRuntimeApp;
import com.example.embedded.FailedStartApp;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

/** A failed start says why, leaves nothing active and does not disturb the application, which ends with exit code 0. */
public class EmbeddedFailureIT {

    private static final Pattern LOG_LINE = Pattern.compile("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d [A-Z]+ .*");

    @Test
    public void beforeAnythingIsRegistered() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("failure-no-resources", FailedStartApp.class)
                .appArgs("no-resources").run();

        assertFailed(run, "java.lang.IllegalArgumentException: The start request has no resources");
        run.assertValue("transformers added", "0");
        run.assertValue("transformers added later", "0");
    }

    @Test
    public void afterTheTransformerIsRegistered() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("failure-transformer", FailedStartApp.class).run();

        assertFailed(run, "java.lang.IllegalStateException: refused by the test");
        run.assertValue("transformers added", "1");
        run.assertValue("transformers removed", "1");
        run.assertValue("transformers added later", "1");
    }

    @Test
    public void whenTheStartCannotBeLinked() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("failure-no-start-class", BrokenRuntimeApp.class)
                .runtimeWithout(EmbeddedStart.class).run();

        assertReported(run, "java.lang.NoClassDefFoundError: com/jitlogic/zorka/embedded/EmbeddedStart",
                "EmbeddedAgent");
        run.assertValue("transformers added", "0");
    }

    /** The reason is the first exception, not the one of reporting it. */
    @Test
    public void whenTheFailureCannotBeHandled() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("failure-no-messages-class", BrokenRuntimeApp.class)
                .runtimeWithout(Messages.class).run();

        assertReported(run, "java.lang.IllegalArgumentException: The start request has no resources",
                "EmbeddedStart");
        assertTrue("the second exception is lost\n" + run.diag, run.zorkaLines().contains(
                "\tSuppressed: java.lang.NoClassDefFoundError: com/jitlogic/zorka/embedded/Messages"));
        run.assertValue("transformers added", "0");
    }

    private static void assertFailed(EmbeddedFork.Run run, String reason) {
        run.assertValue("agent", "false");
        run.assertValue("service", "null");
        assertReported(run, reason, "EmbeddedStart");
    }

    /** @param thrower class of the entry package that is in the stack trace */
    private static void assertReported(EmbeddedFork.Run run, String reason, String thrower) {
        run.assertValue("reason", reason);
        run.assertValue("constructing threads", "0");

        List<String> messages = run.zorkaLines().stream()
                .filter(l -> LOG_LINE.matcher(l).matches()).collect(Collectors.toList());
        assertEquals("lines with a level\n" + run.diag, 1, messages.size());
        assertTrue(run.diag, messages.get(0).contains(
                " ERROR zorka Zorka did not start: " + reason + ". The application runs without Zorka."));
        assertTrue("no stack trace\n" + run.diag, run.zorkaLines().stream()
                .anyMatch(l -> l.startsWith("\tat com.jitlogic.zorka.embedded." + thrower + ".")));

        run.assertValue("refused start", EmbeddedAgent.ALREADY_STARTED);
        assertEquals(run.diag, Collections.emptyList(), run.linesBetween("refused start begins", "refused start"));
    }
}
