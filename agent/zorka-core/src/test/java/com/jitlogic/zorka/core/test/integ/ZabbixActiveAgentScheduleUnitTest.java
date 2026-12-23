package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveTask;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixUtils;
import com.jitlogic.zorka.core.test.integ.support.FakeZabbixActiveServer;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Which items of an active check response the Zabbix active agent schedules: every item except those the
 * prefix rejects. A malformed key is scheduled, as on the passive path where it gets a not-supported reply.
 * A reply that cannot be read or parsed is skipped: the agent keeps what it has scheduled and asks again.
 */
public class ZabbixActiveAgentScheduleUnitTest {

    private static final String MALFORMED = "zorka.jmx[\"java\",\"x\",\"y\"]+1";

    private FakeZabbixActiveServer server;
    private ScheduledThreadPoolExecutor scheduler;
    private ZabbixActiveAgent agent;
    private volatile Thread agentThread;
    /** Periods (seconds) of the items scheduled so far, cancelled ones included. */
    private final List<Long> itemPeriods = new CopyOnWriteArrayList<Long>();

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
        startAgent(prefix);
    }

    private void startAgent(String prefix) {
        Properties p = new Properties();
        p.setProperty("zabbix.active.server.addr", "127.0.0.1:" + server.port());
        p.setProperty("zabbix.active.check.interval", "1");
        p.setProperty("zorka.hostname", "test");
        scheduler = new ScheduledThreadPoolExecutor(1) {
            @Override
            public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period,
                                                          TimeUnit unit) {
                ScheduledFuture<?> future = super.scheduleAtFixedRate(command, initialDelay, period, unit);
                if (command instanceof ZabbixActiveTask) {
                    itemPeriods.add(unit.toSeconds(period));
                }
                return future;
            }
        };
        ZabbixKeyDispatcher dispatcher = new ZabbixKeyDispatcher(new ZabbixKeyRegistry(), prefix, Runnable::run, scheduler, 100);
        agent = new ZabbixActiveAgent(new ZorkaConfig(p), dispatcher, scheduler) {
            @Override
            protected long startDelay() {
                agentThread = Thread.currentThread();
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

    private List<Future<?>> scheduledTasks() {
        List<Future<?>> tasks = new ArrayList<Future<?>>();
        for (Runnable r : scheduler.getQueue()) {
            tasks.add((Future<?>) r);
        }
        return tasks;
    }

    /** Starts an agent against a server that gives these replies first, then two items. */
    private void startWithReplies(byte[]... replies) throws Exception {
        server = new FakeZabbixActiveServer("2+3", MALFORMED);
        server.queueReplies(replies);
        startAgent(null);
    }

    private void assertRepliesSurvived() throws Exception {
        assertTrue("the agent asks again after each reply", server.awaitReplies(10000));
        assertTrue("zabbix.active thread lives", agentThread.isAlive());
    }

    @Test(timeout = 20000)
    public void unparseableReplyIsSkipped() throws Exception {
        startWithReplies(ZabbixUtils.zbx_format("garbage"));

        assertRepliesSurvived();
        assertEquals("sender, cleaner and two items", 4, awaitTasks(4));
    }

    @Test(timeout = 20000)
    public void connectionClosedWithoutReplyIsSkipped() throws Exception {
        startWithReplies(new byte[0]);

        assertRepliesSurvived();
        assertEquals("sender, cleaner and two items", 4, awaitTasks(4));
    }

    @Test(timeout = 20000)
    public void badRepliesKeepScheduledItems() throws Exception {
        start(null, "2+3", MALFORMED);
        assertEquals("sender, cleaner and two items", 4, awaitTasks(4));
        List<Future<?>> scheduled = scheduledTasks();

        server.queueReplies(
            new byte[0],
            ZabbixUtils.zbx_format("garbage"),
            "{\"response\":\"success\",\"data\":[]}".getBytes("ISO-8859-1"),
            ZabbixUtils.zbx_format("{\"response\":\"success\",\"data\":["),
            ZabbixUtils.zbx_format("[1,2]"));

        assertRepliesSurvived();
        for (Future<?> task : scheduled) {
            assertFalse("task still scheduled", task.isDone());
        }
    }

    @Test(timeout = 20000)
    public void itemDroppedByOneReplyIsScheduledWhenListedAgain() throws Exception {
        start(null, "2+3", MALFORMED);
        assertEquals("sender, cleaner and two items", 4, awaitTasks(4));

        List<Future<?>> scheduled = scheduledTasks();

        server.queueReplies(ZabbixUtils.zbx_format("{\"response\":\"failed\"}"));
        assertRepliesSurvived();
        int dropped = 0;
        for (Future<?> task : scheduled) {
            dropped += task.isCancelled() ? 1 : 0;
        }
        assertEquals("both items dropped", 2, dropped);

        assertEquals("sender, cleaner and two items again", 4, awaitTasks(4));
    }

    @Test(timeout = 20000)
    public void replyThatCannotBeScheduledIsSkipped() throws Exception {
        startWithReplies(ZabbixUtils.zbx_format("{\"response\":\"success\",\"data\":[null]}"));

        assertRepliesSurvived();
        assertEquals("sender, cleaner and two items", 4, awaitTasks(4));
    }

    /** Serves one reply with these items (raw JSON) and returns the periods of the items scheduled, sorted. */
    private List<Long> periodsFor(String items) throws Exception {
        server = new FakeZabbixActiveServer();
        server.queueReplies(ZabbixUtils.zbx_format("{\"response\":\"success\",\"data\":[" + items + "]}"));
        startAgent(null);
        assertRepliesSurvived();
        List<Long> periods = new ArrayList<Long>(itemPeriods);
        Collections.sort(periods);
        return periods;
    }

    private static String item(String key, String delay) {
        return "{\"key\":\"" + key + "\",\"delay\":" + delay + "}";
    }

    @Test(timeout = 20000)
    public void unusableItemsDoNotKeepTheOthersFromBeingScheduled() throws Exception {
        List<Long> periods = periodsFor(String.join(",",
            "null",
            item("a[1]", "31"),
            item("b[zero]", "0"),
            item("c[2]", "32"),
            item("d[negative]", "-1"),
            "{\"delay\":35}",
            item("e[3]", "33"),
            "1",
            item("f[unreadable]", "\"x\""),
            item("g[4]", "34"),
            "{\"key\":\"h[none]\"}"));

        assertEquals(Arrays.asList(31L, 32L, 33L, 34L), periods);
    }

    @Test(timeout = 20000)
    public void delayStringsAreScheduledAsSeconds() throws Exception {
        List<Long> periods = periodsFor(String.join(",",
            item("a[plain]", "\"30\""),
            item("b[seconds]", "\"30s\""),
            item("c[minutes]", "\"5m\"")));

        assertEquals(Arrays.asList(30L, 30L, 300L), periods);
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
