package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.ServerSocket;
import java.util.Properties;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@link ZabbixActiveAgent#shutdown()} stops its thread and its scheduled tasks, on any JDK. */
public class ZabbixActiveAgentStopUnitTest {

    private static final String THREAD = "ZORKA-zabbix.active-main";

    private ScheduledThreadPoolExecutor scheduler;
    private ZorkaConfig config;
    private ZabbixActiveAgent agent;

    @Before
    public void setUp() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        Properties p = new Properties();
        p.setProperty("zabbix.active.server.addr", "127.0.0.1:" + port);
        p.setProperty("zorka.hostname", "test");
        scheduler = new ScheduledThreadPoolExecutor(1);
        config = new ZorkaConfig(p);
        agent = new ZabbixActiveAgent(config, null, scheduler);
    }

    @After
    public void tearDown() {
        scheduler.shutdownNow();
    }

    private static Thread find() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (THREAD.equals(t.getName()) && t.isAlive()) {
                return t;
            }
        }
        return null;
    }

    @Test(timeout = 10000)
    public void shutdownRightAfterStartEndsThread() throws Exception {
        assertNull("no leftover thread", find());
        agent.start();
        Thread t = find();
        assertNotNull(t);

        long t0 = System.currentTimeMillis();
        agent.shutdown();
        assertTrue("shutdown took too long", System.currentTimeMillis() - t0 < 1500);

        t.join(2000);
        assertFalse(t.isAlive());
        agent.shutdown(); // twice is harmless
    }

    @Test(timeout = 10000)
    public void shutdownAfterTasksWereScheduledCancelsSenderAndCleaner() throws Exception {
        // Without its 10 s start delay the agent connects and schedules its sender and cleaner tasks at once.
        agent = new ZabbixActiveAgent(config, null, scheduler) {
            @Override
            protected long startDelay() {
                return 0;
            }
        };
        agent.start();
        Thread t = find();
        assertNotNull(t);
        for (int i = 0; i < 50 && scheduler.getQueue().size() < 2; i++) {
            Thread.sleep(100);
        }
        assertEquals(2, scheduler.getQueue().size());

        agent.shutdown();

        t.join(2000);
        assertFalse(t.isAlive());
        for (Runnable r : scheduler.getQueue()) {
            assertTrue("task still scheduled: " + r, ((Future<?>) r).isCancelled());
        }
    }
}
