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
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Properties;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/**
 * What becomes of log messages around {@code AgentConfig.initLoggers()}: with no log output on, with one, with two, and with
 * a syslog output that cannot be set up.
 */
public class AgentConfigNoLogOutputUnitTest {

    /** Starts per test with two outputs: an output shut down too early wins the race in some of them. */
    private static final int STARTS = 100;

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
        install(oldTrapper);
    }

    /** Installs the trapper and shuts down the output it replaces. */
    private static void install(ZorkaTrapper trapper) {
        ZorkaTrapper installed = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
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
        return new AgentConfig(Collections.singletonList(ConfigLayer.of(props)), key -> "my." + key);
    }

    /** A logger of the running test only. */
    private Logger logger(String name) {
        return LoggerFactory.getLogger(getClass().getName() + "." + test.getMethodName() + "." + name);
    }

    /** The log file, once the output has written what it was given. */
    private static String logFile(File dir) throws Exception {
        ((ZorkaDrainable) ZorkaLoggerFactory.getInstance().getTrapper()).drain(10000);
        return logFileNow(dir);
    }

    /** The log file as it is now. */
    private static String logFileNow(File dir) throws Exception {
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
    public void messageLoggedBeforeReachesTheLogFileAndTheConsole() throws Exception {
        Logger log = logger("before");
        PrintStream stdout = System.out;
        for (int i = 0; i < STARTS; i++) {
            install(held);
            File dir = tmp.newFolder("log" + i);
            String message = "before start " + i + ".";
            log.error(message);

            ByteArrayOutputStream console = new ByteArrayOutputStream();
            System.setOut(new PrintStream(console, true));
            try {
                config("zorka.log.file", "yes", "zorka.log.dir", dir.getPath(), "zorka.log.console", "yes").initLoggers();
            } finally {
                System.setOut(stdout);
            }

            String written = logFileNow(dir);
            assertTrue("log file of start " + i + ": " + written, written.contains(message));
            assertTrue("console of start " + i + ": " + console, console.toString().contains(message));
        }
    }

    @Test
    public void messageLoggedBeforeReachesTheLogFileAndSyslog() throws Exception {
        Logger log = logger("before");
        try (DatagramSocket server = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(10000);
            for (int i = 0; i < STARTS; i++) {
                install(held);
                File dir = tmp.newFolder("log" + i);
                String message = "before start " + i + ".";
                log.error(message);

                config("zorka.log.file", "yes", "zorka.log.dir", dir.getPath(), "zorka.log.syslog", "yes",
                        "zorka.log.syslog.addr", "127.0.0.1:" + server.getLocalPort()).initLoggers();

                String written = logFileNow(dir);
                assertTrue("log file of start " + i + ": " + written, written.contains(message));
                awaitPacket(server, message);
            }
        }
    }

    /** Receives packets until one contains the message; fails when none arrives in the socket's timeout. */
    private static void awaitPacket(DatagramSocket server, String message) throws IOException {
        byte[] buf = new byte[65536];
        String received;
        do {
            DatagramPacket packet = new DatagramPacket(buf, buf.length);
            server.receive(packet);
            received = new String(buf, 0, packet.getLength(), StandardCharsets.UTF_8);
        } while (!received.contains(message));
    }

    /** Starts the outputs, logs "after the start" and returns what went to the console. */
    private String consoleOfStart(AgentConfig config) {
        PrintStream stdout = System.out;
        ByteArrayOutputStream console = new ByteArrayOutputStream();
        System.setOut(new PrintStream(console, true));
        try {
            config.initLoggers();
            logger("after").error("after the start");
        } finally {
            System.setOut(stdout);
        }
        return console.toString();
    }

    private static long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    private static String badSyslogAddress(String address, String reason) {
        return "Cannot use my.zorka.log.syslog.addr = '" + address + "': " + reason + ". There is no syslog output.";
    }

    private static int count(String text, String part) {
        return text.split(Pattern.quote(part), -1).length - 1;
    }

    private void assertReportedOnTheConsole(String address, String reason) {
        install(held);
        logger("before").error("before the start");
        long errors = configErrors();

        String console = consoleOfStart(config("zorka.log.syslog", "yes", "zorka.log.syslog.addr", address));

        assertEquals(console, 1, count(console, badSyslogAddress(address, reason)));
        assertTrue(console, console.contains("before the start"));
        assertTrue(console, console.contains("after the start"));
        assertEquals(address, errors + 1, configErrors());
    }

    @Test
    public void syslogHostThatDoesNotResolveIsReportedOnTheConsole() {
        assertReportedOnTheConsole("no-such-host.invalid", "the name does not resolve");
    }

    @Test
    public void syslogPortThatCannotBeUsedIsReportedOnTheConsole() {
        assertReportedOnTheConsole("127.0.0.1:port", "the port is not a number");
        assertReportedOnTheConsole("127.0.0.1:", "the port is not a number");
        assertReportedOnTheConsole("127.0.0.1:99999", "the port is out of range");
        assertReportedOnTheConsole("127.0.0.1:0", "the port is out of range");
    }

    @Test
    public void badSyslogAddressLeavesTheLogFileOn() throws Exception {
        File dir = tmp.newFolder("log");
        long errors = configErrors();

        String console = consoleOfStart(config("zorka.log.file", "yes", "zorka.log.dir", dir.getPath(),
                "zorka.log.syslog", "yes", "zorka.log.syslog.addr", "no-such-host.invalid"));

        assertEquals("", console);
        String written = logFile(dir);
        assertTrue(written, written.contains(badSyslogAddress("no-such-host.invalid", "the name does not resolve")));
        assertTrue(written, written.contains("after the start"));
        assertEquals(errors + 1, configErrors());
    }

    @Test
    public void badSyslogAddressBesideALogFileWithoutDirectoryBringsTheConsole() {
        long errors = configErrors();

        String console = consoleOfStart(config("zorka.log.file", "yes",
                "zorka.log.syslog", "yes", "zorka.log.syslog.addr", "127.0.0.1:port"));

        assertTrue(console, console.contains("my.zorka.log.file has no effect"));
        assertTrue(console, console.contains(badSyslogAddress("127.0.0.1:port", "the port is not a number")));
        assertEquals(errors + 2, configErrors());
    }

    @Test
    public void usableSyslogAddressGetsTheMessagesAndLeavesTheConsoleOff() throws Exception {
        try (DatagramSocket server = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(10000);
            long errors = configErrors();

            String console = consoleOfStart(config("zorka.log.syslog", "yes",
                    "zorka.log.syslog.addr", "127.0.0.1:" + server.getLocalPort()));

            awaitPacket(server, "after the start");
            assertEquals("", console);
            assertEquals(errors, configErrors());
        }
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
