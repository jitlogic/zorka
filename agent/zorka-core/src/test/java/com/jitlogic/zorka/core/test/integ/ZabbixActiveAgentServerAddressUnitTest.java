package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveSenderTask;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveTask;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.FakeZabbixActiveServer;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Which server the Zabbix active agent talks to: its choice from the list {@code zabbix.server.addr}, the default
 * port, and what it does with an address it cannot use. Names resolve as the test says, not through DNS: a name the
 * test gives an address stands for another machine, a literal address for this one.
 */
public class ZabbixActiveAgentServerAddressUnitTest {

    /**
     * Keys no Module provides, one per server: the "not supported" result of an item is data the sender has to
     * deliver, and an item is new, so it gives a result again, when the agent moves to the other server.
     */
    private static final String KEY = "no.such.key";
    private static final String OTHER_KEY = "no.other.key";
    private static final long WAIT = 10000;

    private FakeZabbixActiveServer first;
    private FakeZabbixActiveServer second;
    private ScheduledThreadPoolExecutor scheduler;
    private final Properties props = new Properties();
    private ZabbixActiveAgent agent;
    private volatile Thread agentThread;
    private final MemoryTrapper trapper = new MemoryTrapper();
    private ZorkaTrapper oldTrapper;

    /** Names that resolve now, with their address; any other name ending in {@code .test} does not resolve. */
    private final Map<String, String> names = new ConcurrentHashMap<String, String>();
    private final AtomicInteger lookups = new AtomicInteger();
    /** Set while the resolver refuses to answer, with an exception it does not declare. */
    private volatile boolean forbidden;
    private long errorsBefore;

    @Before
    public void setUp() throws Exception {
        first = new FakeZabbixActiveServer(KEY);
        second = new FakeZabbixActiveServer(OTHER_KEY);
        scheduler = new ScheduledThreadPoolExecutor(2);
        props.setProperty("zabbix.active.check.interval", "1");
        props.setProperty("zabbix.active.sender.interval", "1");
        props.setProperty("zorka.hostname", "test");
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // the swap hands over what earlier tests logged
        errorsBefore = configErrors();
    }

    @After
    public void tearDown() throws Exception {
        if (agent != null) {
            agent.shutdown();
        }
        scheduler.shutdownNow();
        first.close();
        second.close();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private void start() {
        ZabbixKeyDispatcher dispatcher =
            new ZabbixKeyDispatcher(new ZabbixKeyRegistry(), null, Runnable::run, scheduler, 100);
        agent = new ZabbixActiveAgent(new ZorkaConfig(props), dispatcher, scheduler) {
            @Override
            protected long startDelay() {
                agentThread = Thread.currentThread();
                return 0;
            }

            @Override
            protected long itemStartDelay() {
                return 0;
            }

            @Override
            protected InetAddress resolve(String host) throws UnknownHostException {
                if (!host.endsWith(".test")) {
                    return super.resolve(host);
                }
                lookups.incrementAndGet();
                if (forbidden) {
                    throw new SecurityException("lookup forbidden by the test");
                }
                String address = names.get(host);
                if (address == null) {
                    throw new UnknownHostException(host + ": unknown to the test");
                }
                return InetAddress.getByAddress(host, InetAddress.getByName(address).getAddress());
            }

            @Override
            protected boolean isLocal(InetAddress addr) {
                return !addr.toString().contains(".test/");
            }
        };
        agent.start();
    }

    private void reload() {
        trapper.drain();
        agent.shutdown();
        agent.restart();
    }

    private String one() {
        return "127.0.0.1:" + first.port();
    }

    /** The second server under a name of another machine. */
    private String other() {
        names.put("zbx.test", "127.0.0.1");
        return "zbx.test:" + second.port();
    }

    private void assertTalksTo(FakeZabbixActiveServer server, FakeZabbixActiveServer not) throws Exception {
        assertTrue("active checks asked", server.awaitReplies(WAIT));
        assertFalse("the other server is asked too", not.awaitReplies(1500));
        assertNotNull("results sent to the same server", server.awaitItem(keyOf(server), WAIT));
        assertTrue("zabbix.active thread lives", agentThread.isAlive());
    }

    private String keyOf(FakeZabbixActiveServer server) {
        return server == first ? KEY : OTHER_KEY;
    }

    private void awaitLookups(int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + WAIT;
        while (lookups.get() < count) {
            assertTrue("name not tried again", System.currentTimeMillis() < deadline);
            Thread.sleep(20);
        }
    }

    private List<String> messages(ZorkaLogLevel level) {
        List<String> messages = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == level && "ZabbixActiveAgent".equals(m.getTag())) {
                messages.add(m.getMsg() + (m.getE() != null ? " [" + m.getE() + "]" : ""));
            }
        }
        return messages;
    }

    private void assertLogged(ZorkaLogLevel level, String... parts) {
        for (String message : messages(level)) {
            boolean all = true;
            for (String part : parts) {
                all &= message.contains(part);
            }
            if (all) {
                return;
            }
        }
        fail("no " + level + " message with " + Arrays.toString(parts) + " in " + messages(level));
    }

    private static long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    /** Configuration errors counted since the test began. */
    private long countedErrors() {
        return configErrors() - errorsBefore;
    }

    private void assertNoNullAddressLogged() {
        for (String message : messages(ZorkaLogLevel.INFO)) {
            assertFalse(message, message.contains("null:"));
        }
    }

    @Test(timeout = 30000)
    public void listGoesToTheFirstAddressThatIsNotThisMachine() throws Exception {
        String list = one() + ", " + other();
        props.setProperty("zabbix.server.addr", list);

        start();

        assertTalksTo(second, first);
        assertLogged(ZorkaLogLevel.INFO, "Active checks go to 'zbx.test:" + second.port() + "'", "zabbix.server.addr");
    }

    @Test(timeout = 30000)
    public void listOfLocalAddressesGoesToTheFirst() throws Exception {
        props.setProperty("zabbix.server.addr", one() + ",127.0.0.1:" + second.port());

        start();

        assertTalksTo(first, second);
        assertLogged(ZorkaLogLevel.INFO, "Active checks go to '" + one() + "'", "zabbix.server.addr");
    }

    @Test(timeout = 30000)
    public void activeServerAddrOverridesTheList() throws Exception {
        props.setProperty("zabbix.server.addr", one() + "," + other());
        props.setProperty("zabbix.active.server.addr", one());

        start();

        assertTalksTo(first, second);
    }

    @Test(timeout = 30000)
    public void entryThatDoesNotResolveDoesNotStopTheChoice() throws Exception {
        String list = "gone.test," + one() + "," + other();
        props.setProperty("zabbix.server.addr", list);

        start();

        assertTalksTo(second, first);
        assertLogged(ZorkaLogLevel.ERROR, "zabbix.server.addr = '" + list + "'", "'gone.test'", "does not resolve",
            "UnknownHostException");
    }

    @Test(timeout = 30000)
    public void addressThatCannotBeUsedAtStartIsReportedOnceAndTriedAgain() throws Exception {
        String value = "zbx.test:" + first.port();
        props.setProperty("zabbix.server.addr", value);

        start();
        assertEquals("counted at start", 1, countedErrors());
        awaitLookups(4);

        assertTrue("zabbix.active thread lives", agentThread.isAlive());
        assertEquals(messages(ZorkaLogLevel.ERROR).toString(), 1, messages(ZorkaLogLevel.ERROR).size());
        assertLogged(ZorkaLogLevel.ERROR, "Cannot use zabbix.server.addr = '" + value + "'", "does not resolve",
            "will try again every 1 seconds", "UnknownHostException: zbx.test: unknown to the test");
        assertEquals("not counted again when tried again", 1, countedErrors());
        assertNoNullAddressLogged();

        names.put("zbx.test", "127.0.0.1");

        assertTalksTo(first, second);
        assertLogged(ZorkaLogLevel.INFO, "will send Active Checks to zbx.test/127.0.0.1:" + first.port());
    }

    @Test(timeout = 30000)
    public void localAddressGivesWayToTheServerOnceItsNameResolves() throws Exception {
        props.setProperty("zabbix.server.addr", one() + ",zbx.test:" + second.port());
        start();
        assertTalksTo(first, second);

        names.put("zbx.test", "127.0.0.1");

        assertTrue("the server is asked once its name resolves", second.awaitReplies(WAIT));
        assertFalse("the local address is still asked", first.awaitReplies(1500));
        assertNotNull("results sent to the server", second.awaitItem(OTHER_KEY, WAIT));
    }

    /**
     * Holds back the first run of the sender, as a busy host does, until an item is evaluated meanwhile. A run that
     * has begun is not stopped by the cancel of its task.
     */
    private static class SlowSenderScheduler extends ScheduledThreadPoolExecutor {
        final CountDownLatch begun = new CountDownLatch(1);
        final CountDownLatch evaluated = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(1);

        SlowSenderScheduler() {
            super(2);
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, long delay, long period, TimeUnit unit) {
            Runnable run = task instanceof ZabbixActiveSenderTask ? () -> send(task)
                : task instanceof ZabbixActiveTask ? () -> evaluate(task) : task;
            return super.scheduleAtFixedRate(run, delay, period, unit);
        }

        private void send(Runnable sender) {
            boolean first = begun.getCount() > 0;
            begun.countDown();
            if (first) {
                long deadline = System.currentTimeMillis() + WAIT;
                while (evaluated.getCount() > 0 && System.currentTimeMillis() < deadline) {
                    try {
                        evaluated.await(50, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException e) {
                        // the cancel: the run goes on
                    }
                }
            }
            sender.run();
            if (first) {
                finished.countDown();
            }
        }

        private void evaluate(Runnable item) {
            item.run();
            if (begun.getCount() == 0) {
                evaluated.countDown();
            }
        }
    }

    @Test(timeout = 30000)
    public void senderRunThatOutlivesTheChangeOfTheAddressTakesNoResultsOfTheNewServer() throws Exception {
        scheduler.shutdownNow();
        SlowSenderScheduler slow = new SlowSenderScheduler();
        scheduler = slow;
        props.setProperty("zabbix.server.addr", one() + ",zbx.test:" + second.port());
        start();
        assertTrue("sender runs", slow.begun.await(WAIT, TimeUnit.MILLISECONDS));

        names.put("zbx.test", "127.0.0.1");

        assertTrue("run of the old sender ends", slow.finished.await(2 * WAIT, TimeUnit.MILLISECONDS));
        assertNull("result of the new server sent to the old one", first.awaitItem(OTHER_KEY, 0));
        assertNotNull("result sent to the new server", second.awaitItem(OTHER_KEY, WAIT));
    }

    @Test(timeout = 30000)
    public void reloadWhileTheServerNameDoesNotResolveStaysOnTheServer() throws Exception {
        props.setProperty("zabbix.server.addr", one() + "," + other());
        start();
        assertTalksTo(second, first);

        names.remove("zbx.test");
        assertEquals(0, countedErrors());
        reload();
        assertEquals("counted on a reload", 1, countedErrors());

        assertTrue("still asks the server", second.awaitReplies(WAIT));
        assertFalse("does not fall back to the local address", first.awaitReplies(1500));
        assertLogged(ZorkaLogLevel.ERROR, "'zbx.test:" + second.port() + "': the name does not resolve",
            "Keeping the previous address zbx.test:" + second.port());
    }

    @Test(timeout = 30000)
    public void reloadThatTakesTheServerOutGoesToTheLocalAddress() throws Exception {
        props.setProperty("zabbix.server.addr", one() + "," + other());
        start();
        assertTalksTo(second, first);

        props.setProperty("zabbix.server.addr", one());
        reload();

        assertTrue("asks the address left in the list", first.awaitReplies(WAIT));
        assertFalse("the server taken out is still asked", second.awaitReplies(1500));
    }

    @Test(timeout = 30000)
    public void nameThatDoesNotResolveAfterReloadIsTakenOnceItDoes() throws Exception {
        props.setProperty("zabbix.server.addr", one());
        start();
        assertTalksTo(first, second);

        props.setProperty("zabbix.server.addr", "zbx.test:" + second.port());
        reload();
        assertTrue("keeps the previous address", first.awaitReplies(WAIT));

        names.put("zbx.test", "127.0.0.1");

        assertTrue("takes the new address", second.awaitReplies(WAIT));
        assertFalse("the previous address is still asked", first.awaitReplies(1500));
        assertNotNull("results sent to the new address", second.awaitItem(OTHER_KEY, WAIT));
    }

    @Test(timeout = 30000)
    public void zabbixServerPortIsThePortOfAnAddressGivenWithoutOne() throws Exception {
        props.setProperty("zabbix.server.port", String.valueOf(first.port()));
        props.setProperty("zabbix.server.addr", "127.0.0.1");
        start();
        assertTalksTo(first, second);

        props.setProperty("zabbix.server.port", String.valueOf(second.port()));
        props.setProperty("zabbix.active.server.addr", "127.0.0.1");
        reload();
        assertTrue("asks on the new port", second.awaitReplies(WAIT));
        assertFalse("still asks on the old port", first.awaitReplies(1500));

        props.setProperty("zabbix.active.server.addr", one());
        reload();
        assertTrue("an address with a port keeps it", first.awaitReplies(WAIT));
    }

    @Test(timeout = 30000)
    public void zabbixServerPortThatIsNotANumberIsReported() throws Exception {
        props.setProperty("zabbix.server.port", "abc");
        props.setProperty("zabbix.server.addr", "127.0.0.1");

        start();

        assertLogged(ZorkaLogLevel.ERROR, "zabbix.server.addr = '127.0.0.1'", "zabbix.server.port = 'abc'",
            "not a number");
        assertNoNullAddressLogged();
    }

    @Test(timeout = 30000)
    public void portThatCannotBeUsedIsReportedOnceAndNotTriedAgain() throws Exception {
        props.setProperty("zabbix.server.addr", "zbx.test:70000");
        names.put("zbx.test", "127.0.0.1");

        start();
        Thread.sleep(2500); // two check intervals

        assertTrue("zabbix.active thread lives", agentThread.isAlive());
        assertEquals("only a reload can change a port", 1, lookups.get());
        assertEquals(messages(ZorkaLogLevel.ERROR).toString(), 1, messages(ZorkaLogLevel.ERROR).size());
        assertLogged(ZorkaLogLevel.ERROR, "'zbx.test:70000'", "out of range");
        assertFalse(messages(ZorkaLogLevel.ERROR).toString(),
            messages(ZorkaLogLevel.ERROR).get(0).contains("try again"));
    }

    @Test(timeout = 30000)
    public void badServerPortIsLoggedOnceWhileANameIsTriedAgain() throws Exception {
        props.setProperty("zabbix.server.port", "abc");
        String list = "127.0.0.1,zbx.test,gone.test";
        props.setProperty("zabbix.server.addr", list);
        names.put("zbx.test", "127.0.0.1");

        start();
        awaitLookups(8);
        names.put("gone.test", "127.0.0.1");
        Thread.sleep(2500); // the name resolves now; the port is as bad as before

        List<String> errors = messages(ZorkaLogLevel.ERROR);
        assertEquals(errors.toString(), 2, errors.size());
        assertLogged(ZorkaLogLevel.ERROR, "zabbix.server.port = 'abc' is not a number");
        assertLogged(ZorkaLogLevel.ERROR, "'gone.test': the name does not resolve", "will try again every 1 seconds");
        for (String error : errors) {
            assertEquals(error, error.contains("does not resolve"), error.contains("try again"));
        }
        assertEquals(1, countedErrors());
    }

    @Test(timeout = 30000)
    public void listInActiveServerAddrIsReportedAsOne() throws Exception {
        String value = "127.0.0.1,zbx.test";
        props.setProperty("zabbix.active.server.addr", value);

        start();

        assertLogged(ZorkaLogLevel.ERROR, "zabbix.active.server.addr = '" + value + "'",
            "takes one address, not a list");
        assertEquals(messages(ZorkaLogLevel.ERROR).toString(), 1, messages(ZorkaLogLevel.ERROR).size());
        assertEquals("nothing to look up", 0, lookups.get());
    }

    @Test(timeout = 30000)
    public void retryThatFailsUnexpectedlyDoesNotEndTheThread() throws Exception {
        props.setProperty("zabbix.server.addr", one() + ",zbx.test:" + second.port());
        start();
        assertTalksTo(first, second);

        forbidden = true;
        awaitLookups(lookups.get() + 2);

        assertTrue("zabbix.active thread lives", agentThread.isAlive());
        assertTrue("the address in use is still asked", first.awaitReplies(WAIT));

        forbidden = false;
        names.put("zbx.test", "127.0.0.1");
        assertTrue("tried again afterwards", second.awaitReplies(WAIT));
    }

    @Test(timeout = 30000)
    public void portThatIsNotANumberAtStartDoesNotStopTheAgent() throws Exception {
        props.setProperty("zabbix.active.server.addr", "127.0.0.1:abc");

        start();

        assertLogged(ZorkaLogLevel.ERROR, "zabbix.active.server.addr = '127.0.0.1:abc'", "not a number");
        assertNoNullAddressLogged();
    }

    @Test(timeout = 30000)
    public void ipv6AddressesAreTakenWithAndWithoutAPort() throws Exception {
        try (Socket s = new Socket("::1", first.port())) {
            assertTrue(s.isConnected());
        } catch (IOException e) {
            Assume.assumeTrue("no IPv6 loopback on this host: " + e, false);
        }
        props.setProperty("zabbix.server.port", String.valueOf(first.port()));
        props.setProperty("zabbix.server.addr", "::1");
        start();
        assertTalksTo(first, second);

        props.setProperty("zabbix.server.addr", "[::1]:" + second.port());
        reload();
        assertTrue("bracketed address with a port", second.awaitReplies(WAIT));
    }

    @Test(timeout = 30000)
    public void thisMachineIsItsLoopbackAndInterfaceAddresses() throws Exception {
        class Probe extends ZabbixActiveAgent {
            Probe() {
                super(new ZorkaConfig(new Properties()), null, scheduler);
            }

            boolean local(InetAddress addr) {
                return isLocal(addr);
            }
        }
        Probe probe = new Probe();

        List<InetAddress> local = new ArrayList<InetAddress>();
        for (String literal : new String[]{"127.0.0.1", "127.0.1.1", "::1", "0.0.0.0", "::"}) {
            local.add(InetAddress.getByName(literal));
        }
        for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            local.addAll(Collections.list(nif.getInetAddresses()));
        }
        for (InetAddress addr : local) {
            assertTrue("this machine: " + addr, probe.local(addr));
        }
        // documentation ranges: no interface has them
        assertFalse(probe.local(InetAddress.getByName("192.0.2.1")));
        assertFalse(probe.local(InetAddress.getByName("2001:db8::1")));
    }
}
