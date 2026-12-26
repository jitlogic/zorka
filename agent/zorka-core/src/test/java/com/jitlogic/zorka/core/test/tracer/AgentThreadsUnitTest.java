package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.ZicoOutput;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import com.jitlogic.zorka.core.util.DaemonThreadFactory;
import com.jitlogic.zorka.core.util.TaskScheduler;
import org.junit.Test;

import java.lang.reflect.Method;
import java.net.ServerSocket;
import java.util.HashMap;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** The threads the agent creates (output senders, pools, schedulers, Zabbix active) are {@link AgentThread}s. */
public class AgentThreadsUnitTest extends ZorkaFixture {

    private static Thread find(String name) {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (name.equals(t.getName()) && t.isAlive()) {
                return t;
            }
        }
        return null;
    }

    private static Thread runOn(java.util.concurrent.Executor executor) throws Exception {
        final AtomicReference<Thread> seen = new AtomicReference<Thread>();
        final CountDownLatch done = new CountDownLatch(1);
        executor.execute(new Runnable() {
            public void run() {
                seen.set(Thread.currentThread());
                done.countDown();
            }
        });
        assertTrue(done.await(5, TimeUnit.SECONDS));
        return seen.get();
    }

    @Test(timeout = 10000)
    public void daemonThreadFactoryCreatesNamedDaemonAgentThreads() throws Exception {
        ScheduledExecutorService pool = Executors.newScheduledThreadPool(1, new DaemonThreadFactory("agent-threads-test"));
        try {
            Thread t = runOn(pool);
            assertTrue(String.valueOf(t), t instanceof AgentThread);
            assertTrue(t.isDaemon());
            assertEquals("agent-threads-test-1", t.getName());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test(timeout = 10000)
    public void daemonThreadFactoryThreadsHaveNormalPriorityWhoeverCreatesThem() throws Exception {
        final DaemonThreadFactory factory = new DaemonThreadFactory("agent-threads-prio");
        final AtomicReference<Thread> created = new AtomicReference<Thread>();
        Thread low = new Thread(() -> created.set(factory.newThread(() -> { })));
        low.setPriority(Thread.MIN_PRIORITY);
        low.start();
        low.join();

        assertEquals(Thread.NORM_PRIORITY, created.get().getPriority());
    }

    /** A real scheduler: the one {@code ModuleContext.schedule} (Prometheus push, metric scans) runs tasks on. */
    private static final class RealScheduler extends TaskScheduler {
        RealScheduler() {
            super();
        }
    }

    @Test(timeout = 10000)
    public void taskSchedulerRunsTasksOnAnAgentThread() throws Exception {
        final AtomicReference<Thread> seen = new AtomicReference<Thread>();
        final CountDownLatch done = new CountDownLatch(1);

        new RealScheduler().schedule(new Runnable() {
            public void run() {
                seen.set(Thread.currentThread());
                done.countDown();
            }
        }, 60000, 0);

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertTrue(String.valueOf(seen.get()), seen.get() instanceof AgentThread);
        assertTrue(seen.get().isDaemon());
    }

    @Test(timeout = 10000)
    public void agentInstanceScheduledPoolRunsTasksOnAnAgentThread() throws Exception {
        Method m = agentInstance.getClass().getDeclaredMethod("getScheduledExecutor");
        m.setAccessible(true);
        ScheduledExecutorService pool = (ScheduledExecutorService) m.invoke(agentInstance);

        Thread t = runOn(pool);

        assertTrue(String.valueOf(t), t instanceof AgentThread);
    }

    private static final class Zico extends ZicoOutput {
        Zico() {
            super(new ZorkaConfig(new Properties()), new HashMap<String, String>(), new SymbolRegistry(),
                    new HttpTraceTransport(request -> null));
        }

        @Override
        protected void process(List<SymbolicRecord> obj) {
        }
    }

    @Test(timeout = 10000)
    public void zicoOutputThreadIsAnAgentThread() throws Exception {
        Zico zico = new Zico();
        zico.start();
        try {
            Thread t = find("ZORKA-ZORKA-CBOR-OUTPUT");
            assertNotNull(t);
            assertTrue(String.valueOf(t), t instanceof AgentThread);
        } finally {
            zico.shutdown();
        }
    }

    @Test(timeout = 10000)
    public void zabbixActiveAgentThreadIsAnAgentThread() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        Properties p = new Properties();
        p.setProperty("zabbix.active.server.addr", "127.0.0.1:" + port);
        p.setProperty("zorka.hostname", "test");
        ScheduledThreadPoolExecutor scheduler = new ScheduledThreadPoolExecutor(1);
        ZabbixActiveAgent agent = new ZabbixActiveAgent(new ZorkaConfig(p), null, scheduler);
        agent.start();
        try {
            Thread t = find("ZORKA-zabbix.active-main");
            assertNotNull(t);
            assertTrue(String.valueOf(t), t instanceof AgentThread);
        } finally {
            agent.shutdown();
            scheduler.shutdownNow();
        }
    }
}
