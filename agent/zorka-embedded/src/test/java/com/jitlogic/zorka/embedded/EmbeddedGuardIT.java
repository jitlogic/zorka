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

import com.example.embedded.SecondStartApp;
import com.example.embedded.StandaloneApp;
import com.example.embedded.StartBesideApp;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.*;

/** One Agent per JVM: a refused start says why, prints nothing and leaves the running Agent alone. */
public class EmbeddedGuardIT {

    @Test
    public void aSecondStartIsRefused() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("second-start", SecondStartApp.class).run();

        run.assertValue("first", "null");
        run.assertValue("counted", "3");
        assertRefused(run, EmbeddedAgent.ALREADY_STARTED);
        run.assertValue("transformers added", "1");
        run.assertValue("transformers removed", "0");
        run.assertValue("same agent", "true");
        run.assertValue("counted again", "5");
    }

    @Test
    public void aStartBesideARunningOneIsRefusedAtOnce() throws Exception {
        EmbeddedFork.Run run = new EmbeddedFork("start-beside", StartBesideApp.class).run();

        assertRefused(run, EmbeddedAgent.ALREADY_STARTED);
        run.assertValue("answered while the first was running", "true");
        run.assertValue("first", "null");
        run.assertValue("transformers added", "1");
        run.assertValue("transformers removed", "0");
        run.assertValue("counted", "3");
    }

    @Test
    public void nextToAStandaloneAgentTheStartIsRefused() throws Exception {
        // the second setting: ZorkaControl waits until the Agent knows the platform MBean server
        EmbeddedFork.Run run = new EmbeddedFork("standalone", StandaloneApp.class)
                .standalone("zabbix = no\nzorka.mbs.autoregister = yes\n").run();

        run.assertValue("counted", "3");
        assertRefused(run, EmbeddedAgent.STANDALONE_PRESENT);
        run.assertValue("transformers added", "0");
        run.assertValue("counted again", "5");
        run.assertValue("ZorkaControl", "[zorka:type=ZorkaControl,name=ZorkaControl]");
        assertFalse("slf4j complains\n" + run.diag, run.zorkaLines().stream().anyMatch(l -> l.startsWith("SLF4J")));
    }

    private static void assertRefused(EmbeddedFork.Run run, String reason) {
        run.assertValue("refused start", reason);
        assertEquals("printed during the refused start\n" + run.diag, Collections.emptyList(),
                run.linesBetween("refused start begins", "refused start"));
    }
}
