package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.http.HttpConfig;
import com.jitlogic.zorka.common.http.HttpServer;
import com.jitlogic.zorka.common.util.AgentThread;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import org.junit.Test;

import java.net.InetAddress;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Threads created by the shared code of the agent are {@link AgentThread}s. */
public class AgentThreadUnitTest {

    @Test(timeout = 10000)
    public void agentThreadRunsItsRunnableUnderTheGivenName() throws Exception {
        final AtomicReference<Thread> seen = new AtomicReference<Thread>();
        AgentThread t = new AgentThread(new Runnable() {
            public void run() {
                seen.set(Thread.currentThread());
            }
        }, "agent-thread-test");

        t.start();
        t.join();

        assertSame(t, seen.get());
        assertEquals("agent-thread-test", t.getName());
        assertTrue(t instanceof Thread);
    }

    private static final class Out extends ZorkaAsyncThread<String> {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Thread> thread = new AtomicReference<Thread>();

        Out() {
            super("agent-thread-test-out", 16, 1);
        }

        @Override
        protected void process(List<String> items) {
            thread.set(Thread.currentThread());
            done.countDown();
        }
    }

    @Test(timeout = 10000)
    public void asyncOutputWithQueueProcessesOnAnAgentThread() throws Exception {
        Out out = new Out();
        out.start();
        try {
            out.submit("a");
            assertTrue(out.done.await(5, TimeUnit.SECONDS));
            assertTrue(String.valueOf(out.thread.get()), out.thread.get() instanceof AgentThread);
        } finally {
            out.shutdown();
        }
    }

    @Test(timeout = 10000)
    public void httpServerAcceptsOnAnAgentThread() throws Exception {
        final CountDownLatch accepted = new CountDownLatch(1);
        final AtomicReference<Thread> thread = new AtomicReference<Thread>();
        Executor executor = new Executor() {
            public void execute(Runnable command) {
                thread.set(Thread.currentThread()); // called by the accepting thread
                accepted.countDown();
            }
        };
        HttpServer server = new HttpServer("agent-thread-test", "127.0.0.1", 0, new HttpConfig(), null, executor, null);
        server.start(); // not stopped: HttpServer.stop() ends in Thread.stop(), unsupported on current JDKs
        Socket s = new Socket(InetAddress.getByName("127.0.0.1"), server.getLocalPort());
        try {
            assertTrue(accepted.await(5, TimeUnit.SECONDS));
        } finally {
            s.close();
        }
        assertTrue(String.valueOf(thread.get()), thread.get() instanceof AgentThread);
    }
}
