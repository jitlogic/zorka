/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** TcpService.stop() must end the accept thread and free the port without Thread.stop() (unsupported since JDK 20). */
public class TcpServiceStopUnitTest {

    private static final String THREAD_NAME = "ZORKA-stoptest-main";

    private final ThreadPoolExecutor executor = (ThreadPoolExecutor) Executors.newCachedThreadPool();

    private TcpService service;

    @After
    public void tearDown() {
        if (service != null) {
            service.stop();
        }
        executor.shutdownNow();
    }

    @Test(timeout = 10000)
    public void stopEndsThreadFreesPortAndAllowsRestart() throws Exception {
        service = service(new GreetingSessions());
        service.restart();
        int port = service.localPort();
        assertTrue("accept thread should run", acceptThreadAlive());

        service.stop();

        assertFalse("accept thread should be gone", acceptThreadAlive());
        assertPortFree(port);

        service.stop(); // second stop is a no-op

        service.start();
        assertServes(service.localPort());
    }

    @Test(timeout = 10000)
    public void stopReturnsWhenAcceptThreadIsBusy() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<Thread> busy = new AtomicReference<Thread>();
        final AtomicBoolean first = new AtomicBoolean(true);

        service = service(new GreetingSessions() {
            @Override
            public Runnable getSession(Socket socket, Runnable received) {
                if (first.getAndSet(false)) {
                    busy.set(Thread.currentThread());
                    entered.countDown();
                    awaitUninterruptibly(release);
                }
                return super.getSession(socket, received);
            }
        });
        service.restart();
        int port = service.localPort();

        Socket client = new Socket(InetAddress.getByName("127.0.0.1"), port);
        try {
            assertTrue("session factory not called", entered.await(2, TimeUnit.SECONDS));

            service.stop();
            assertPortFree(port);

            service.start();
            release.countDown();
            busy.get().join(2000);
            assertFalse("old accept thread should end", busy.get().isAlive());
            assertServes(service.localPort());
        } finally {
            release.countDown();
            client.close();
        }
    }

    @Test(timeout = 10000)
    public void rejectedConnectionIsClosed() throws Exception {
        executor.shutdown(); // rejects all work, as the connection pool does when its queue is full
        service = service(new GreetingSessions());
        service.restart();

        Socket client = new Socket(InetAddress.getByName("127.0.0.1"), service.localPort());
        try {
            client.setSoTimeout(2000);
            assertEquals("connection should be closed", -1, client.getInputStream().read());
        } finally {
            client.close();
        }
    }

    private TcpService service(TcpSessionFactory sessions) {
        Properties props = new Properties();
        props.setProperty("stoptest.listen.addr", "127.0.0.1");
        props.setProperty("stoptest.listen.port", "0");
        props.setProperty("stoptest.server.addr", "127.0.0.1");
        return new TcpService(new ZorkaConfig(props), executor, sessions, "stoptest", "127.0.0.1", 10055, 10000);
    }

    /** Sessions that send one byte and close the connection. */
    private static class GreetingSessions implements TcpSessionFactory {
        @Override
        public Runnable getSession(final Socket socket, Runnable received) {
            return new Runnable() {
                @Override
                public void run() {
                    try {
                        socket.getOutputStream().write('!');
                        socket.close();
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                }
            };
        }
    }

    private static void assertServes(int port) throws IOException {
        Socket client = new Socket(InetAddress.getByName("127.0.0.1"), port);
        try {
            client.setSoTimeout(2000);
            assertEquals('!', client.getInputStream().read());
        } finally {
            client.close();
        }
    }

    private static void assertPortFree(int port) throws IOException {
        new ServerSocket(port, 0, InetAddress.getByName("127.0.0.1")).close();
    }

    private static boolean acceptThreadAlive() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (THREAD_NAME.equals(t.getName()) && t.isAlive()) {
                return true;
            }
        }
        return false;
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        while (true) {
            try {
                latch.await();
                return;
            } catch (InterruptedException e) {
                // a session factory that does not react to interrupts
            }
        }
    }
}
