package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.test.integ.support.FakeZabbixActiveServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A reload ({@code shutdown()} then {@code restart()} on the same object) reads the server address again, and keeps the
 * one it has when the new value is not usable.
 */
public class ZabbixActiveAgentReloadUnitTest {

    private FakeZabbixActiveServer first;
    private FakeZabbixActiveServer second;
    private ScheduledThreadPoolExecutor scheduler;
    private final Properties props = new Properties();
    private ZabbixActiveAgent agent;
    private long startDelay;
    private final MemoryTrapper trapper = new MemoryTrapper();
    private ZorkaTrapper oldTrapper;

    @Before
    public void setUp() throws Exception {
        first = new FakeZabbixActiveServer();
        second = new FakeZabbixActiveServer();
        scheduler = new ScheduledThreadPoolExecutor(1);
        props.setProperty("zabbix.active.check.interval", "1");
        props.setProperty("zorka.hostname", "test");
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
    }

    @After
    public void tearDown() throws Exception {
        if (agent != null) {
            agent.shutdown();
        }
        scheduler.shutdownNow();
        first.close();
        second.close();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private void start() {
        agent = new ZabbixActiveAgent(new ZorkaConfig(props), null, scheduler) {
            @Override
            protected long startDelay() {
                return startDelay;
            }
        };
        agent.start();
    }

    private void reload() {
        trapper.drain();
        agent.shutdown();
        agent.restart();
    }

    /**
     * Starts on the first server, reloads with the value under the key, and expects the agent to stay on the first
     * server and to say so.
     */
    private void assertKeptAfterReload(String key, String value) throws Exception {
        String old = "127.0.0.1:" + first.port();
        props.setProperty(key, old);
        start();
        assertTrue("first server is asked", first.awaitReplies(5000));

        props.setProperty(key, value);
        reload();

        assertTrue("first server is still asked", first.awaitReplies(5000));
        assertFalse("second server is not asked", second.awaitReplies(1500));
        assertLogged(ZorkaLogLevel.ERROR, "Cannot use " + key + " = '" + value + "'",
                "Keeping the previous address " + old + " (/127.0.0.1:" + first.port() + ")");
        assertLogged(ZorkaLogLevel.INFO, "will send Active Checks to /127.0.0.1:" + first.port());
    }

    /** Fails when no message of the level since the last reload holds all the parts. */
    private void assertLogged(ZorkaLogLevel level, String... parts) {
        List<String> messages = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == level) {
                boolean all = true;
                for (String part : parts) {
                    all &= m.getMsg().contains(part);
                }
                if (all) {
                    return;
                }
                messages.add(m.getMsg());
            }
        }
        fail("no " + level + " message with " + Arrays.toString(parts) + " in " + messages);
    }

    @Test(timeout = 20000)
    public void nameThatDoesNotResolveKeepsHostAndPort() throws Exception {
        assertKeptAfterReload("zabbix.server.addr", "no-such-host.invalid:" + second.port());

        // the next usable value is taken
        props.setProperty("zabbix.server.addr", "127.0.0.1:" + second.port());
        reload();
        assertTrue("second server is asked", second.awaitReplies(5000));
    }

    @Test(timeout = 20000)
    public void nameWithoutPortThatDoesNotResolveKeepsThePort() throws Exception {
        assertKeptAfterReload("zabbix.server.addr", "no-such-host.invalid");
    }

    @Test(timeout = 20000)
    public void portThatIsNotANumberKeepsTheAddress() throws Exception {
        assertKeptAfterReload("zabbix.server.addr", "127.0.0.1:abc");
    }

    @Test(timeout = 20000)
    public void listWhereThePortShouldBeKeepsTheAddress() throws Exception {
        assertKeptAfterReload("zabbix.active.server.addr", "127.0.0.1:" + second.port() + ",127.0.0.3");
    }

    @Test(timeout = 20000)
    public void portOutOfRangeKeepsTheAddress() throws Exception {
        assertKeptAfterReload("zabbix.active.server.addr", "127.0.0.1:70000");
    }

    @Test(timeout = 20000)
    public void nothingButAColonDoesNotEndTheThread() throws Exception {
        props.setProperty("zabbix.server.addr", "127.0.0.1:" + first.port());
        startDelay = 60000; // no connection to whatever listens on the default port
        start();

        props.setProperty("zabbix.server.addr", ":");
        reload();

        // an empty host is the loopback, without a port the default one, as for an empty value
        assertLogged(ZorkaLogLevel.INFO, "Active Checks to localhost/127.0.0.1:10051");
    }

    @Test(timeout = 20000)
    public void connectsToTheNewZabbixServerAddressAfterReload() throws Exception {
        props.setProperty("zabbix.server.addr", "127.0.0.1:" + first.port());
        start();
        assertTrue("first server is asked", first.awaitReplies(5000));

        props.setProperty("zabbix.server.addr", "127.0.0.1:" + second.port());
        reload();

        assertTrue("second server is asked after the reload", second.awaitReplies(5000));
        assertFalse("first server is not asked any more", first.awaitReplies(2500));
    }
}
