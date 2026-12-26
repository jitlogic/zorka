package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.tracedata.MetricsRegistry;
import com.jitlogic.zorka.common.tracedata.PerfRecord;
import com.jitlogic.zorka.common.tracedata.PerfSample;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixTraceOutput;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.spy.output.STraceHttpOutput;
import com.jitlogic.zorka.core.spy.stracer.STraceBufChunk;
import org.junit.After;
import org.junit.Test;

import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A stop (thread interrupt) during the retry back-off of a trace output ends the retry loop and keeps the interrupt flag.
 * The back-off (5 s) is longer than the 2 s bound of the tests, so a swallowed interrupt shows as a live thread.
 */
public class TraceOutputInterruptUnitTest {

    private static final String ZABBIX_THREAD = "ZORKA-zabbix-output";

    private ZorkaAsyncThread<SymbolicRecord> output;

    @After
    public void tearDown() {
        if (output != null) {
            output.stop();
        }
    }

    /** HTTP endpoint that is always down: records its callers and fails every request. */
    private static class DownEndpoint implements HttpHandler {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<Thread> caller = new AtomicReference<Thread>();
        final CountDownLatch first = new CountDownLatch(1);

        @Override
        public com.jitlogic.zorka.common.http.HttpMessage handle(com.jitlogic.zorka.common.http.HttpMessage message) {
            caller.compareAndSet(null, Thread.currentThread());
            calls.incrementAndGet();
            first.countDown();
            throw new RuntimeException("down");
        }
    }

    private static Map<String, String> conf(int qlen) {
        Map<String, String> conf = new HashMap<String, String>();
        conf.put("http.retry.time", "5000");
        conf.put("http.retries", "10");
        conf.put("http.retry.exp", "2");
        conf.put("http.qlen", "" + qlen);
        return conf;
    }

    private static SymbolicRecord strace() {
        return new STraceBufChunk(0);
    }

    private static SymbolicRecord ltrace(SymbolRegistry reg) {
        TraceRecord tr = new TraceRecord();
        tr.setClassId(reg.symbolId("com.example.Foo"));
        tr.setMethodId(reg.symbolId("bar"));
        tr.setSignatureId(reg.symbolId("()V"));
        tr.setMarker(new TraceMarker(tr, reg.symbolId("trace"), 1L));
        return tr;
    }

    private static void awaitBackOff(Thread t) throws Exception {
        for (int i = 0; i < 200 && t.getState() != Thread.State.TIMED_WAITING; i++) {
            Thread.sleep(10);
        }
        assertEquals("thread should wait in the back-off", Thread.State.TIMED_WAITING, t.getState());
    }

    private static Thread zabbixThread() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (ZABBIX_THREAD.equals(t.getName()) && t.isAlive()) {
                return t;
            }
        }
        return null;
    }

    private static int closedPort() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    // --- Zico outputs -------------------------------------------------------------------------------------------

    private void zicoAsync(boolean ltrace) throws Exception {
        SymbolRegistry reg = new SymbolRegistry();
        DownEndpoint ep = new DownEndpoint();
        ZorkaConfig cfg = new ZorkaConfig(new Properties());
        SymbolicRecord rec;
        if (ltrace) {
            output = new LTraceOutput(cfg, conf(16), reg, new HttpTraceTransport(ep));
            rec = ltrace(reg);
        } else {
            output = new STraceHttpOutput(cfg, conf(16), reg, new HttpTraceTransport(ep));
            rec = strace();
        }
        output.start();
        assertTrue(output.submit(rec));
        assertTrue("endpoint not called", ep.first.await(2, TimeUnit.SECONDS));
        Thread t = ep.caller.get();
        awaitBackOff(t);

        output.stop();

        t.join(2000);
        assertFalse("output thread still alive after stop", t.isAlive());
        assertEquals("no retry after stop", 1, ep.calls.get());
    }

    private void zicoSync(boolean ltrace) throws Exception {
        final SymbolRegistry reg = new SymbolRegistry();
        final DownEndpoint ep = new DownEndpoint();
        ZorkaConfig cfg = new ZorkaConfig(new Properties());
        final SymbolicRecord rec;
        if (ltrace) {
            output = new LTraceOutput(cfg, conf(0), reg, new HttpTraceTransport(ep));
            rec = ltrace(reg);
        } else {
            output = new STraceHttpOutput(cfg, conf(0), reg, new HttpTraceTransport(ep));
            rec = strace();
        }
        final ZorkaAsyncThread<SymbolicRecord> out = output;
        final AtomicBoolean flag = new AtomicBoolean();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                out.submit(rec);
                flag.set(Thread.currentThread().isInterrupted());
            }
        });
        t.start();
        assertTrue("endpoint not called", ep.first.await(2, TimeUnit.SECONDS));
        awaitBackOff(t);

        t.interrupt();

        t.join(2000);
        assertFalse("caller still retrying after interrupt", t.isAlive());
        assertTrue("interrupt flag was swallowed", flag.get());
    }

    @Test(timeout = 10000)
    public void stopEndsRetryingSTraceOutput() throws Exception {
        zicoAsync(false);
    }

    @Test(timeout = 10000)
    public void stopEndsRetryingLTraceOutput() throws Exception {
        zicoAsync(true);
    }

    @Test(timeout = 10000)
    public void interruptKeepsFlagInSynchronousSTraceOutput() throws Exception {
        zicoSync(false);
    }

    @Test(timeout = 10000)
    public void interruptKeepsFlagInSynchronousLTraceOutput() throws Exception {
        zicoSync(true);
    }

    // --- Zabbix output ------------------------------------------------------------------------------------------

    /** Exposes process() so that it runs on the caller's thread. */
    private static class SyncZabbixOutput extends ZabbixTraceOutput {
        SyncZabbixOutput(int port) throws Exception {
            super(new SymbolRegistry(), new MetricsRegistry(), "127.0.0.1", port, "test", 16, 1024, 10, 5000, 2, 1000, 0);
        }

        void processNow(List<SymbolicRecord> l) {
            process(l);
        }
    }

    private static SymbolicRecord perf() {
        return new PerfRecord(0, 0, "x", new ArrayList<PerfSample>());
    }

    @Test(timeout = 10000)
    public void stopEndsRetryingZabbixOutput() throws Exception {
        assertNull("no leftover thread", zabbixThread());
        output = new ZabbixTraceOutput(new SymbolRegistry(), new MetricsRegistry(), "127.0.0.1", closedPort(),
                "test", 16, 1024, 10, 5000, 2, 1000, 0);
        output.start();
        Thread t = zabbixThread();
        assertNotNull(t);
        assertTrue(output.submit(perf()));
        awaitBackOff(t);

        output.stop();

        t.join(2000);
        assertFalse("output thread still alive after stop", t.isAlive());
    }

    @Test(timeout = 10000)
    public void interruptKeepsFlagInSynchronousZabbixOutput() throws Exception {
        final SyncZabbixOutput out = new SyncZabbixOutput(closedPort());
        final AtomicBoolean flag = new AtomicBoolean();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                List<SymbolicRecord> l = new ArrayList<SymbolicRecord>();
                l.add(perf());
                out.processNow(l);
                flag.set(Thread.currentThread().isInterrupted());
            }
        });
        t.start();
        awaitBackOff(t);

        t.interrupt();

        t.join(2000);
        assertFalse("caller still retrying after interrupt", t.isAlive());
        assertTrue("interrupt flag was swallowed", flag.get());
    }
}
