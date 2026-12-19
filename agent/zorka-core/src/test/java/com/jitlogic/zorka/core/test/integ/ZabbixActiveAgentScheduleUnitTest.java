package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.FakeZabbixActiveServer;
import org.junit.After;
import org.junit.Test;

import java.util.Properties;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import static org.junit.Assert.assertEquals;

/**
 * Which items of an active check response the Zabbix active agent schedules: every item except those the
 * prefix rejects. A malformed key is scheduled, as on the passive path where it gets a not-supported reply.
 */
public class ZabbixActiveAgentScheduleUnitTest {

    private static final String MALFORMED = "zorka.jmx[\"java\",\"x\",\"y\"]+1";

    private FakeZabbixActiveServer server;
    private ScheduledThreadPoolExecutor scheduler;
    private ZabbixActiveAgent agent;

    @After
    public void tearDown() throws Exception {
        if (agent != null) {
            agent.shutdown();
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        if (server != null) {
            server.close();
        }
    }

    private void start(String prefix, String... keys) throws Exception {
        server = new FakeZabbixActiveServer(keys);

        Properties p = new Properties();
        p.setProperty("zabbix.active.server.addr", "127.0.0.1:" + server.port());
        p.setProperty("zabbix.active.check.interval", "1");
        p.setProperty("zorka.hostname", "test");
        scheduler = new ScheduledThreadPoolExecutor(1);
        ZabbixKeyDispatcher dispatcher = new ZabbixKeyDispatcher(new ZabbixKeyRegistry(), prefix, Runnable::run, scheduler, 100);
        agent = new ZabbixActiveAgent(new ZorkaConfig(p), dispatcher, scheduler) {
            @Override
            protected long startDelay() {
                return 0;
            }
        };
        agent.start();
    }

    private int liveTasks() {
        int n = 0;
        for (Runnable r : scheduler.getQueue()) {
            if (!((Future<?>) r).isCancelled()) {
                n++;
            }
        }
        return n;
    }

    /** Waits until the expected number of tasks is scheduled (or 10 s pass) and returns the count then. */
    private int awaitTasks(int expected) throws Exception {
        for (int i = 0; i < 100 && liveTasks() < expected; i++) {
            Thread.sleep(100);
        }
        Thread.sleep(300);
        return liveTasks();
    }

    @Test(timeout = 20000)
    public void malformedFormerScriptExpressionIsScheduled() throws Exception {
        start(null, MALFORMED, "2+3");

        assertEquals("sender, cleaner and two items", 4, awaitTasks(4));
    }

    @Test(timeout = 20000)
    public void prefixRejectedItemIsNotScheduled() throws Exception {
        start("test", "t.str[other,x]", MALFORMED);

        assertEquals("sender, cleaner and the malformed item", 3, awaitTasks(3));
    }
}
