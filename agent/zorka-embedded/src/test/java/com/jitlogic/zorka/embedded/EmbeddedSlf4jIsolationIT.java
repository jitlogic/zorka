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

import com.example.embedded.App;
import com.example.embedded.Slf4jApp;
import com.jitlogic.zorka.agent.AgentFork;
import com.jitlogic.zorka.agent.Slf4jIsolationIT;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

/**
 * The slf4j of the Runtime and the application's slf4j do not see each other with a late start: the application, with
 * slf4j and Logback in its loader, starts the Agent through the test launcher, then logs. The console has the
 * application's output, so the Agent's log goes to a file.
 */
public class EmbeddedSlf4jIsolationIT extends Slf4jIsolationIT {

    /** The run of the test method: JUnit makes an instance for each. */
    private EmbeddedFork fork;

    @Override
    protected Path newHome(String name) throws IOException {
        fork = new EmbeddedFork("slf4j-" + name, Slf4jApp.class);
        return fork.dir();
    }

    @Override
    protected AgentFork.Result start(Path home, List<String> jvmOptions, List<String> classpath, String marker)
            throws Exception {
        // the console stays off by default with a log file
        fork.property("zorka.log", "INFO")
                .property("zorka.log.file", "yes")
                .property("zorka.log.dir", home.resolve("log").toString())
                .jvmArgs(jvmOptions.toArray(new String[0]))
                .appArgs(marker);
        for (String entry : classpath) {
            fork.appJar(entry);
        }
        return fork.run().result;
    }

    @Override
    protected void assertAgentSlf4j(Path home, AgentFork.Result r) throws IOException {
        assertTrue("agent did not start\n" + r.diag, r.output.contains(App.PREFIX + "reason=null"));
        // written through the Runtime's slf4j: the file is there also when that has no provider
        assertTrue("no line of the Agent's start in its log\n" + r.diag,
                agentLog(home, r).contains(" INFO AgentConfig Starting ZORKA agent "));
    }
}
