package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.FakeZabbixActiveServer;
import com.jitlogic.zorka.core.test.integ.support.ZabbixKeyTestObjects;
import org.junit.After;
import org.junit.Test;

import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * What the Zabbix active agent reports to the server per item: a value for a key that works, the not-supported
 * state with the error message for a key that is unknown, malformed or fails. A key the prefix rejects is not sent.
 */
public class ZabbixActiveAgentNotSupportedUnitTest {

    private static final String MALFORMED = "zorka.jmx[\"java\",\"x\",\"y\"]+1";
    private static final long WAIT = 10000;

    private FakeZabbixActiveServer server;
    private ScheduledThreadPoolExecutor scheduler;
    private ExecutorService mainExecutor;
    private ZabbixActiveAgent agent;

    @After
    public void tearDown() throws Exception {
        if (agent != null) {
            agent.shutdown();
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        if (mainExecutor != null) {
            mainExecutor.shutdownNow();
        }
        if (server != null) {
            server.close();
        }
    }

    private void start(String... keys) throws Exception {
        server = new FakeZabbixActiveServer(keys);

        Properties p = new Properties();
        p.setProperty("zabbix.active.server.addr", "127.0.0.1:" + server.port());
        p.setProperty("zabbix.active.check.interval", "1");
        p.setProperty("zabbix.active.sender.interval", "1");
        p.setProperty("zorka.hostname", "test");

        ZabbixKeyRegistry registry = new ZabbixKeyRegistry();
        registry.registerCore(new ZabbixKeyTestObjects.Sample());
        scheduler = new ScheduledThreadPoolExecutor(2);
        // key methods run apart from the scheduler thread that waits for them
        mainExecutor = Executors.newSingleThreadExecutor();
        ZabbixKeyDispatcher dispatcher = new ZabbixKeyDispatcher(registry, "test", Runnable::run, mainExecutor, 1000);
        agent = new ZabbixActiveAgent(new ZorkaConfig(p), dispatcher, scheduler) {
            @Override
            protected long startDelay() {
                return 0;
            }

            @Override
            protected long itemStartDelay() {
                return 0;
            }
        };
        agent.start();
    }

    private Map<String, Object> item(String key) throws Exception {
        Map<String, Object> item = server.awaitItem(key, WAIT);
        assertNotNull("item never reached the server: " + key + ", got " + server.agentData(), item);
        return item;
    }

    private void assertNotSupported(String key, String message) throws Exception {
        Map<String, Object> item = item(key);
        assertEquals(key, 1, ((Number) item.get("state")).intValue());
        assertEquals(key, message, item.get("value"));
    }

    @Test(timeout = 20000)
    public void unknownAndMalformedKeysAreReportedNotSupported() throws Exception {
        start("nosuch.key[test]", MALFORMED);

        assertNotSupported("nosuch.key[test]", "unknown key");
        assertNotSupported(MALFORMED, "invalid key syntax");
    }

    @Test(timeout = 20000)
    public void nonAsciiKeyReachesTheServerIntact() throws Exception {
        start("nosuch.zażółć[test]");

        assertNotSupported("nosuch.zażółć[test]", "unknown key");
    }

    @Test(timeout = 20000)
    public void failingAndEmptyKeysAreReportedNotSupported() throws Exception {
        start("t.fail[test]", "t.null[test]");

        assertNotSupported("t.fail[test]", "boom");
        assertNotSupported("t.null[test]", "key returned no value");
    }

    @Test(timeout = 20000)
    public void workingKeyIsSentAsValueAndPrefixRejectedKeyIsNotSent() throws Exception {
        start("t.str[other,x]", "t.str[test,abc]", "nosuch.key[test]");

        Map<String, Object> ok = item("t.str[test,abc]");
        assertEquals("str:abc", ok.get("value"));
        assertFalse("a normal item carries no state", ok.containsKey("state"));

        item("nosuch.key[test]"); // sent after the rejected one was due
        assertNull("prefix-rejected key was sent", server.awaitItem("t.str[other,x]", 500));
    }
}
