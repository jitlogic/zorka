package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.JSONWriter;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckQueryItem;
import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckResponse;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixUtils;
import org.junit.After;
import org.junit.Test;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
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

    private ServerSocket server;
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

    private static ActiveCheckQueryItem item(String key) {
        ActiveCheckQueryItem itm = new ActiveCheckQueryItem();
        itm.setKey(key);
        itm.setDelay(30);
        return itm;
    }

    private void start(String prefix, String... keys) throws Exception {
        List<ActiveCheckQueryItem> items = new ArrayList<ActiveCheckQueryItem>();
        for (String key : keys) {
            items.add(item(key));
        }
        ActiveCheckResponse resp = new ActiveCheckResponse();
        resp.setResponse("success");
        resp.setData(items);
        final String json = new JSONWriter(false).write(resp);

        server = new ServerSocket(0);
        Thread acceptor = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    ZabbixUtils.decode(s.getInputStream());
                    s.getOutputStream().write(ZabbixUtils.zbx_format(json));
                    s.getOutputStream().flush();
                } catch (Exception e) {
                    // closed
                }
            }
        }, "test-zabbix-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();

        Properties p = new Properties();
        p.setProperty("zabbix.active.server.addr", "127.0.0.1:" + server.getLocalPort());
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
