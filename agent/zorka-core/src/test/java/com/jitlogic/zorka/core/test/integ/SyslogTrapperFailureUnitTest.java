package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.integ.SyslogLib;
import com.jitlogic.zorka.core.integ.SyslogTrapper;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * {@link SyslogTrapper} when something goes wrong: a send that fails and a close that is repeated.
 */
public class SyslogTrapperFailureUnitTest {

    /** A send to port 0 fails with an {@code IOException} without leaving the host. */
    private static final String UNSENDABLE = "127.0.0.1:0";

    private ZorkaTrapper savedTrapper;

    @After
    public void tearDown() {
        if (savedTrapper != null) {
            ZorkaLoggerFactory.getInstance().swapTrapper(savedTrapper);
        }
    }

    @Test(timeout = 10000)
    public void sendErrorOfTheAgentsLogIsCountedNotLoggedIntoItself() {
        SyslogTrapper trapper = new SyslogTrapper(UNSENDABLE, "host", SyslogLib.F_LOCAL0);
        trapper.disableTrapCounter();    // as AgentConfig does: the drop is counted all the same
        savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.getSubmitQueue().clear();    // the swap replays earlier messages
        long dropped = AgentDiagnostics.get(AgentDiagnostics.TRAPS_DROPPED);

        trapper.open();
        try {
            trapper.log(SyslogLib.S_INFO, SyslogLib.F_LOCAL0, "tag", "marker-self-log");
            trapper.runCycle();

            for (String queued : trapper.getSubmitQueue()) {
                assertFalse("send error was logged into the trapper itself: " + queued,
                        queued.contains("marker-self-log"));
            }
            assertTrue("lost record was not counted",
                    AgentDiagnostics.get(AgentDiagnostics.TRAPS_DROPPED) > dropped);
        } finally {
            trapper.close();
        }
    }

    @Test(timeout = 10000)
    public void sendErrorOfAnotherTrapperIsLoggedOnce() {
        MemoryTrapper mem = new MemoryTrapper();
        savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(mem);
        mem.drain(); // a swap hands over what the old memory trapper held
        SyslogTrapper trapper = new SyslogTrapper(UNSENDABLE, "host", SyslogLib.F_LOCAL0);

        trapper.open();
        try {
            trapper.log(SyslogLib.S_INFO, SyslogLib.F_LOCAL0, "tag", "marker-other-log");
            trapper.runCycle();
        } finally {
            trapper.close();
        }

        List<MemoryTrapper.TrapperMessage> lines = new ArrayList<MemoryTrapper.TrapperMessage>();
        for (MemoryTrapper.TrapperMessage m : mem.getAll()) {
            if (m.getMsg().contains("Cannot send syslog packet") && m.getMsg().contains("marker-other-log")) {
                lines.add(m);
            }
        }
        assertEquals(1, lines.size());
        assertEquals(ZorkaLogLevel.ERROR, lines.get(0).getLogLevel());
        assertTrue(String.valueOf(lines.get(0).getE()), lines.get(0).getE() instanceof IOException);
    }

    @Test(timeout = 10000)
    public void startedTrapperEndsItsThreadOnShutdownAndCanBeStartedAgain() throws Exception {
        final BlockingQueue<Thread> threads = new LinkedBlockingQueue<Thread>();
        final List<RuntimeException> failures = new CopyOnWriteArrayList<RuntimeException>();
        DatagramSocket server = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"));
        server.setSoTimeout(5000);
        SyslogTrapper trapper = new SyslogTrapper("127.0.0.1:" + server.getLocalPort(), "host", SyslogLib.F_LOCAL0) {
            @Override
            public void run() {
                threads.add(Thread.currentThread());
                try {
                    super.run();
                } catch (RuntimeException e) {
                    failures.add(e);
                }
            }
        };

        try {
            trapper.start();
            trapper.log(SyslogLib.S_INFO, SyslogLib.F_LOCAL0, "tag", "marker-first");
            awaitPacket(server, "marker-first");
            Thread first = threads.poll(5, TimeUnit.SECONDS);
            assertNotNull("thread did not start", first);

            trapper.shutdown();
            first.join(5000);
            assertFalse("thread still alive after shutdown", first.isAlive());
            assertEquals("[]", failures.toString());

            trapper.start();
            trapper.log(SyslogLib.S_INFO, SyslogLib.F_LOCAL0, "tag", "marker-second");
            awaitPacket(server, "marker-second");
        } finally {
            trapper.shutdown();
            server.close();
        }
    }

    @Test(timeout = 10000)
    public void closeWithoutSocketDoesNothing() {
        SyslogTrapper trapper = new SyslogTrapper(UNSENDABLE, "host", SyslogLib.F_LOCAL0);

        trapper.close();    // never opened

        trapper.open();
        trapper.close();
        trapper.close();
    }

    /** Reads packets until one contains the marker (the trapper may get other lines too); times out otherwise. */
    private static void awaitPacket(DatagramSocket server, String marker) throws IOException {
        DatagramPacket packet = new DatagramPacket(new byte[65536], 65536);
        String text;
        do {
            server.receive(packet);
            text = new String(packet.getData(), 0, packet.getLength(), "US-ASCII");
        } while (!text.contains(marker));
    }
}
