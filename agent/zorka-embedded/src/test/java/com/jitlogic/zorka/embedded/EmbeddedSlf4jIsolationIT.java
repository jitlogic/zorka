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

import com.jitlogic.zorka.agent.AgentFork;
import com.jitlogic.zorka.agent.Slf4jIsolationIT;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * The slf4j of the Runtime and the application's slf4j do not see each other, with the Runtime jar on the bootstrap
 * class path. The Runtime has no {@code premain} and cannot start yet.
 */
public class EmbeddedSlf4jIsolationIT extends Slf4jIsolationIT {

    @Override
    protected Path newHome(String name) throws IOException {
        return AgentFork.newDir("slf4j-isolation", name);
    }

    @Override
    protected AgentFork.Result start(Path home, List<String> args) throws Exception {
        List<String> jvmArgs = new ArrayList<String>();
        jvmArgs.add("-Xbootclasspath/a:" + AgentFork.agentJar());
        jvmArgs.addAll(args);
        // no agent log: nothing is started
        return AgentFork.fork(jvmArgs, home.resolve("zorka.log"));
    }

    @Override
    protected Class<?> mainClass() {
        return EmbeddedSlf4jIsolationApp.class;
    }

    @Override
    protected void assertAgentSlf4j(Path home, AgentFork.Result r) throws IOException {
        assertTrue("the Runtime's slf4j did not bind to Zorka's logger factory\n" + r.diag, r.output.contains(
                "RUNTIME-LOGGER-FACTORY com.jitlogic.zorka.deps.slf4j.impl.ZorkaLoggerFactory"));
        // without it, "the application's line is not in the agent's log" would hold for an empty log too
        assertTrue("the Runtime's line is not in its log\n" + r.diag,
                agentLog(home, r).contains(EmbeddedSlf4jIsolationApp.LINE));
    }

    /** What the Runtime's logger factory got: printed by the forked JVM at its end. */
    @Override
    protected String agentLog(Path home, AgentFork.Result r) {
        int at = r.output.indexOf(EmbeddedSlf4jIsolationApp.SEPARATOR);
        assertTrue("the lines of the Runtime were not printed\n" + r.diag, at >= 0);
        return r.output.substring(at);
    }
}
