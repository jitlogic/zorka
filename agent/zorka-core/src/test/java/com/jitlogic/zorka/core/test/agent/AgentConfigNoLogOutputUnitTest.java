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
package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.common.ZorkaDrainable;
import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.core.AgentConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.TestName;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Properties;

import static org.junit.Assert.*;

/** What becomes of log messages around {@code AgentConfig.initLoggers()}, above all with no log output on. */
public class AgentConfigNoLogOutputUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Rule
    public TestName test = new TestName();

    /** Holds the messages until an output takes over, as at the Agent start. */
    private final MemoryTrapper held = new MemoryTrapper();
    private ZorkaTrapper oldTrapper;

    @Before
    public void setUp() {
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(held);
        held.drain(); // what the replaced one held
    }

    @After
    public void tearDown() {
        ZorkaTrapper installed = ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        if (installed instanceof ZorkaService) {
            ((ZorkaService) installed).shutdown();
        }
    }

    /** A configuration without a home directory, with all log outputs off but those turned on here. */
    private static AgentConfig config(String... kv) {
        Properties props = new Properties();
        props.setProperty("zorka.log.file", "no");
        props.setProperty("zorka.log.syslog", "no");
        props.setProperty("zorka.log.console", "no");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            props.setProperty(kv[i], kv[i + 1]);
        }
        return new AgentConfig(Collections.singletonList(ConfigLayer.of(props)), key -> key);
    }

    /** A logger of the running test only. */
    private Logger logger(String name) {
        return LoggerFactory.getLogger(getClass().getName() + "." + test.getMethodName() + "." + name);
    }

    /** The log file, once the output has written what it was given. */
    private static String logFile(File dir) throws Exception {
        ((ZorkaDrainable) ZorkaLoggerFactory.getInstance().getTrapper()).drain(10000);
        return new String(Files.readAllBytes(new File(dir, "zorka.log").toPath()), StandardCharsets.UTF_8);
    }

    private void assertNoMessageIsHeld(AgentConfig config) {
        Logger before = logger("before");
        before.error("before the start");
        assertFalse(held.getAll().isEmpty());

        config.initLoggers();

        Logger after = logger("after");
        for (int i = 0; i < 500; i++) {
            before.error("message " + i);
            after.error("message " + i);
        }
        assertEquals(0, held.getAll().size());
        assertFalse(ZorkaLoggerFactory.getInstance().getTrapper() instanceof MemoryTrapper);
    }

    @Test
    public void noMessageIsHeldWithAllOutputsOff() {
        assertNoMessageIsHeld(config());
    }

    @Test
    public void noMessageIsHeldWithOnlyALogFileThatHasNoDirectory() {
        assertNoMessageIsHeld(config("zorka.log.file", "yes"));
    }

    @Test
    public void messageLoggedBeforeReachesTheLogFile() throws Exception {
        File dir = tmp.newFolder("log");
        logger("before").error("before the start");

        config("zorka.log.file", "yes", "zorka.log.dir", dir.getPath()).initLoggers();

        assertTrue(logFile(dir).contains("before the start"));
    }

    @Test
    public void outputTurnedOnLaterGetsTheLaterMessages() throws Exception {
        File dir = tmp.newFolder("log");
        AgentConfig config = config();
        Logger log = logger("log");
        config.initLoggers();
        log.error("with no output");

        config.setCfg("zorka.log.file", "yes");
        config.setCfg("zorka.log.dir", dir.getPath());
        config.initLoggers();
        log.error("with a log file");

        String written = logFile(dir);
        assertTrue(written, written.contains("with a log file"));
        assertFalse(written, written.contains("with no output"));
    }
}
