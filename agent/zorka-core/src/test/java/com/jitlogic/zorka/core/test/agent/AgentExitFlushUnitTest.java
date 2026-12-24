package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The agent registers one shutdown hook while the tracer is on; it sends what the trace outputs still hold. */
public class AgentExitFlushUnitTest extends ZorkaFixture {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** Shutdown hooks the agent asked the JVM for. */
    private final List<Thread> hooks = new ArrayList<Thread>();
    private AgentInstance agent;

    @After
    public void tearDown() {
        if (agent != null) {
            agent.shutdown();
        }
    }

    private void start(String tracer, boolean exiting) {
        Properties props = new Properties();
        props.putAll(configProperties);
        props.setProperty("zorka.home.dir", tmp.getRoot().getPath());
        props.setProperty("zabbix", "no");
        props.setProperty("tracer", tracer);
        agent = new AgentInstance(new AgentConfig(props), new TestSpyRetransformer(), catalogs()) {
            @Override
            protected void addShutdownHook(Thread hook) {
                if (exiting) {
                    throw new IllegalStateException("Shutdown in progress");
                }
                hooks.add(hook);
            }
        };
        agent.start();
    }

    @Test
    public void oneHookOfTheAgentWhileTheTracerIsOn() {
        start("yes", false);
        agent.restart();

        assertEquals(1, hooks.size());
        assertEquals("zorka-exit-flush", hooks.get(0).getName());
        assertTrue("its calls are never traced", hooks.get(0) instanceof AgentThread);
    }

    @Test
    public void aReloadThatTurnsTheTracerOnAddsTheHook() {
        start("no", false);
        agent.restart();
        assertEquals(0, hooks.size());

        agent.getConfig().setCfg("tracer", "yes");
        agent.restart();
        agent.restart();

        assertEquals(1, hooks.size());
    }

    @Test
    public void aStartWhileTheJvmExitsGoesOnWithoutAHook() {
        start("yes", true);

        assertEquals(0, hooks.size());
    }

    @Test(timeout = 20000)
    public void theHookSendsWhatIsQueued() throws Exception {
        start("yes", false);
        AtomicInteger sent = new AtomicInteger();
        ZorkaAsyncThread<SymbolicRecord> output = new ZorkaAsyncThread<SymbolicRecord>("exit-flush-test", 16, 1) {
            @Override
            protected void process(List<SymbolicRecord> items) {
                try {
                    Thread.sleep(200);
                    sent.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        output.start();
        agent.getTracer().addOutput(output);
        agent.getTracer().submit(new TraceRecord(null));
        agent.getTracer().submit(new TraceRecord(null));

        hooks.get(0).start();
        hooks.get(0).join();

        assertEquals(2, sent.get());
    }
}
