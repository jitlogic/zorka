package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckResult;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveSenderTask;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixUtils;
import com.jitlogic.zorka.core.test.integ.support.FakeZabbixActiveServer;
import org.junit.After;
import org.junit.Test;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * A server that accepts a connection and never answers does not block the Zabbix active agent: a read times out,
 * the agent asks for its active checks again and sends the unacknowledged results in a later run.
 */
public class ZabbixActiveAgentReadTimeoutUnitTest {

    private static final String KEY = "nosuch.key[test]";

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

    /** Starts an agent with a short read timeout against {@link #server}. */
    private void startAgent() {
        Properties p = new Properties();
        p.setProperty("zabbix.active.server.addr", "127.0.0.1:" + server.port());
        p.setProperty("zabbix.active.check.interval", "1");
        p.setProperty("zabbix.active.sender.interval", "1");
        p.setProperty("zorka.hostname", "test");
        scheduler = new ScheduledThreadPoolExecutor(2);
        ZabbixKeyDispatcher dispatcher = new ZabbixKeyDispatcher(new ZabbixKeyRegistry(), null, Runnable::run, scheduler, 100);
        agent = new ZabbixActiveAgent(new ZorkaConfig(p), dispatcher, scheduler) {
            @Override
            protected long startDelay() {
                return 0;
            }

            @Override
            protected long itemStartDelay() {
                return 0;
            }

            @Override
            protected int readTimeout() {
                return 500;
            }
        };
        agent.start();
    }

    @Test(timeout = 20000)
    public void activeCheckRequestNeverAnsweredIsAskedAgain() throws Exception {
        server = new FakeZabbixActiveServer(KEY);
        server.queueReplies(FakeZabbixActiveServer.NO_REPLY);
        startAgent();

        assertTrue("the agent asks again", server.awaitReplies(10000));
        assertNotNull("the checks are scheduled", server.awaitItem(KEY, 10000));
    }

    @Test(timeout = 20000)
    public void agentDataNeverAnsweredIsSentAgain() throws Exception {
        server = new FakeZabbixActiveServer(KEY);
        server.withholdAgentDataReplies(1);
        startAgent();

        long deadline = System.currentTimeMillis() + 10000;
        while (server.agentData().size() < 2 && System.currentTimeMillis() < deadline) {
            Thread.sleep(50);
        }
        List<String> requests = server.agentData();
        assertTrue("the sender gives up and sends again", requests.size() >= 2);
        assertEquals("the same results", data(requests.get(0)), data(requests.get(1)));
        assertTrue(requests.get(1).contains(KEY));
    }

    /** The cleaner may drop the oldest results while the sender waits for its reply. */
    @Test(timeout = 20000)
    public void onlyAcknowledgedResultsLeaveTheQueue() throws Exception {
        ConcurrentLinkedQueue<ActiveCheckResult> queue = new ConcurrentLinkedQueue<ActiveCheckResult>();
        ActiveCheckResult third = new ActiveCheckResult();
        queue.add(new ActiveCheckResult());
        queue.add(new ActiveCheckResult());
        queue.add(third);

        try (ServerSocket serverSocket = new ServerSocket(0)) {
            serverSocket.setSoTimeout(10000);
            Thread sender = new Thread(new ZabbixActiveSenderTask(InetAddress.getByName("127.0.0.1"),
                serverSocket.getLocalPort(), queue, 2, 10000, new ZorkaConfig(new Properties())), "test-sender");
            sender.start();

            try (Socket s = serverSocket.accept()) {
                ZabbixUtils.decode(s.getInputStream());
                queue.poll(); // as ZabbixActiveCleanerTask does
                s.getOutputStream().write(ZabbixUtils.zbx_format("{\"response\":\"success\"}"));
                s.getOutputStream().flush();
                sender.join(10000);
            }
        }

        assertEquals(Collections.singletonList(third), new ArrayList<ActiveCheckResult>(queue));
    }

    /** The results an {@code agent data} request carries. */
    private static Object data(String request) throws Exception {
        return ((Map<?, ?>) new JSONReader().read(request)).get("data");
    }
}
