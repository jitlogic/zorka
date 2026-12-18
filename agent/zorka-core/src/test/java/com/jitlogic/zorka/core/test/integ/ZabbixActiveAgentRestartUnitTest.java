package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A main thread that outlives {@link ZabbixActiveAgent#stop()} (stuck in a call that ignores interrupts,
 * like a connect to a server that drops SYNs) must not come back to life after a restart.
 */
public class ZabbixActiveAgentRestartUnitTest {

    /** Blocks the first read of the metadata key, ignoring interrupts, until released. */
    private static class BlockingConfig extends ZorkaConfig {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        private volatile boolean blocked;

        BlockingConfig(Properties p) {
            super(p);
        }

        @Override
        public String stringCfg(String key, String defval) {
            if ("zabbix.active.metadata".equals(key) && !blocked) {
                blocked = true;
                entered.countDown();
                boolean interrupted = false;
                while (release.getCount() > 0) {
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            return super.stringCfg(key, defval);
        }
    }

    private static class QuickAgent extends ZabbixActiveAgent {
        QuickAgent(ZorkaConfig config, ScheduledThreadPoolExecutor scheduler) {
            super(config, null, scheduler);
        }

        @Override
        protected long startDelay() {
            return 0;
        }
    }

    private ServerSocket server;
    private Thread acceptor;
    private ScheduledThreadPoolExecutor scheduler;
    private BlockingConfig config;
    private ZabbixActiveAgent agent;

    @Before
    public void setUp() throws Exception {
        server = new ServerSocket(0);
        acceptor = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    ZabbixUtils.decode(s.getInputStream());
                    s.getOutputStream().write(ZabbixUtils.zbx_format("{\"response\":\"success\",\"data\":[]}"));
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
        config = new BlockingConfig(p);
        scheduler = new ScheduledThreadPoolExecutor(1);
        agent = new QuickAgent(config, scheduler);
    }

    @After
    public void tearDown() throws Exception {
        config.release.countDown();
        agent.shutdown();
        scheduler.shutdownNow();
        server.close();
    }

    private static Thread find() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if ("ZORKA-zabbix.active-main".equals(t.getName()) && t.isAlive()) {
                return t;
            }
        }
        return null;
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

    @Test(timeout = 20000)
    public void staleThreadEndsAfterRestartAndLeavesOneSenderAndCleaner() throws Exception {
        agent.start();
        assertTrue("first thread reached the active check", config.entered.await(5, TimeUnit.SECONDS));
        Thread stale = find();

        agent.stop();
        assertTrue("first thread is stuck past stop()", stale.isAlive());

        agent.restart();
        for (int i = 0; i < 50 && liveTasks() < 2; i++) {
            Thread.sleep(100);
        }
        assertEquals("sender and cleaner of the new thread", 2, liveTasks());

        config.release.countDown();
        stale.join(2500);
        assertFalse("stale thread kept running after restart", stale.isAlive());
        assertEquals("still one sender and one cleaner", 2, liveTasks());
    }
}
