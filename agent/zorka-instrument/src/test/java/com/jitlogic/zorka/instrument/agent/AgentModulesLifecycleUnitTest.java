package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.api.TaskHandle;
import com.jitlogic.zorka.core.spy.Tracer;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * What the agent Modules start runs while they live and is gone after a registry stop. Threads are tracked by
 * identity (alive after create minus alive before): other tests in this JVM may leave threads of the same name.
 */
public class AgentModulesLifecycleUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            try {
                fixture.close();
            } catch (UnsupportedOperationException e) {
                // HttpServer.stop() calls Thread.stop() on JDK 20+ when zorka.http is on; it is not fixed here, see
                // 002-AGENT-STREAMING-FIXES/F-JDK17-TESTS. Only the HTTP tests start it.
                if (!httpStarted) {
                    throw e;
                }
            }
        }
    }

    private boolean httpStarted;

    static int httpGet(int port, String path) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        conn.setConnectTimeout(2000);
        // The agent's server leaves the connection open after a 404; the client then reads its body until timeout.
        conn.setReadTimeout(1000);
        try {
            return conn.getResponseCode();
        } finally {
            conn.disconnect();
        }
    }

    static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    static Set<Thread> alive() {
        Set<Thread> ret = Collections.newSetFromMap(new java.util.IdentityHashMap<Thread, Boolean>());
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.isAlive()) {
                ret.add(t);
            }
        }
        return ret;
    }

    /** Polls up to 2 s for new threads of all the names; returns the new threads of those names. */
    static List<Thread> started(Set<Thread> before, String... names) throws InterruptedException {
        Set<String> want = new TreeSet<String>(Arrays.asList(names));
        List<Thread> ret = new ArrayList<Thread>();
        for (int i = 0; i < 200; i++) {
            ret.clear();
            Set<String> seen = new TreeSet<String>();
            for (Thread t : alive()) {
                if (!before.contains(t) && want.contains(t.getName())) {
                    ret.add(t);
                    seen.add(t.getName());
                }
            }
            if (seen.equals(want)) {
                return ret;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("threads not started: " + want + ", found " + ret);
    }

    /** Waits up to 2 s for the threads to end. */
    static void assertGone(Collection<Thread> threads) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000;
        for (Thread t : threads) {
            t.join(Math.max(1, deadline - System.currentTimeMillis()));
        }
        List<String> left = new ArrayList<String>();
        for (Thread t : threads) {
            if (t.isAlive()) {
                left.add(t.getName());
            }
        }
        assertEquals("threads alive 2 s after registry stop", Collections.emptyList(), left);
    }

    private void stopRegistry() {
        fixture.agent().getModuleManager().stop();
    }

    @Test(timeout = 30000)
    public void zabbixServicesStopWithRegistry() throws Exception {
        Set<Thread> before = alive();
        fixture = InstrumentFixture.builder().modules("zabbix")
            .prop("zabbix", "yes")
            .prop("zabbix.listen.addr", "127.0.0.1")
            .prop("zabbix.listen.port", String.valueOf(freePort()))
            .prop("zabbix.active", "yes")
            .prop("zabbix.active.server.addr", "127.0.0.1:" + freePort())
            .start();
        List<Thread> threads = started(before, "ZORKA-zabbix-main", "ZORKA-zabbix.active-main");

        stopRegistry();

        assertGone(threads);
    }

    @Test(timeout = 30000)
    public void jvmStopsHiccupMeterAndSchedules() throws Exception {
        Set<Thread> before = alive();
        fixture = InstrumentFixture.builder().modules("jvm")
            .prop("jvm.thread.monitor", "yes")
            .prop("jvm.thread.dumper", "yes")
            .start();
        List<Thread> threads = started(before, "ZORKA-hiccup-meter");
        JvmModule jvm = fixture.module(JvmModule.class);
        TaskHandle monitor = jvm.monitorTask();
        TaskHandle dumper = jvm.dumperTask();
        assertFalse(monitor.isCancelled());
        assertFalse(dumper.isCancelled());

        stopRegistry();

        assertGone(threads);
        assertTrue(monitor.isCancelled());
        assertTrue(dumper.isCancelled());
    }

    @Test(timeout = 30000)
    public void metricsOutputsSchedulesAndEndpointStopWithRegistry() throws Exception {
        int httpPort = freePort();
        Set<Thread> before = alive();
        httpStarted = true;
        fixture = InstrumentFixture.builder().modules("metrics")
            .prop("graphite", "yes")
            .prop("graphite.addr", "127.0.0.1:" + freePort())
            .prop("prometheus", "yes")
            .prop("zorka.http", "yes")
            .prop("zorka.http.addr", "127.0.0.1")
            .prop("zorka.http.port", String.valueOf(httpPort))
            .start();
        List<Thread> threads = started(before, "ZORKA-GRAPHITE-PUSH-TCP");
        Tracer tracer = fixture.agent().getTracer();
        assertEquals(2, tracer.getOutputs().size());
        assertEquals(200, httpGet(httpPort, "/metrics"));
        List<TaskHandle> tasks = fixture.module(MetricsModule.class).tasks();
        assertEquals(2, tasks.size());

        stopRegistry();

        assertGone(threads);
        assertEquals(Collections.emptyList(), tracer.getOutputs());
        for (TaskHandle t : tasks) {
            assertTrue(t.isCancelled());
        }
        assertEquals(404, httpGet(httpPort, "/metrics"));
    }

    @Test(timeout = 60000)
    public void initStartsEverythingAndRegistryStopStopsIt() throws Exception {
        int httpPort = freePort();
        Set<Thread> before = alive();
        httpStarted = true;
        fixture = InstrumentFixture.builder().modules("init")
            .tracer(true)
            .prop("tracer.net", "yes")
            .prop("tracer.net.http.url", "http://127.0.0.1:" + freePort())
            .prop("jvm.thread.monitor", "yes")
            .prop("jvm.thread.dumper", "yes")
            .prop("graphite", "yes")
            .prop("graphite.addr", "127.0.0.1:" + freePort())
            .prop("prometheus", "yes")
            .prop("zorka.http", "yes")
            .prop("zorka.http.addr", "127.0.0.1")
            .prop("zorka.http.port", String.valueOf(httpPort))
            .prop("zabbix", "yes")
            .prop("zabbix.listen.addr", "127.0.0.1")
            .prop("zabbix.listen.port", String.valueOf(freePort()))
            .prop("zabbix.active", "yes")
            .prop("zabbix.active.server.addr", "127.0.0.1:" + freePort())
            .start();
        assertEquals(set("init", "zabbix", "tracer", "jvm", "metrics"), new HashSet<String>(fixture.createdModules()));
        List<Thread> threads = started(before, "ZORKA-hiccup-meter", "ZORKA-zabbix-main", "ZORKA-zabbix.active-main",
            "ZORKA-ZORKA-CBOR-OUTPUT", "ZORKA-GRAPHITE-PUSH-TCP");
        Tracer tracer = fixture.agent().getTracer();
        assertEquals("CBOR, Graphite and Prometheus outputs", 3, tracer.getOutputs().size());
        assertEquals(200, httpGet(httpPort, "/metrics"));
        List<TaskHandle> tasks = new ArrayList<TaskHandle>(fixture.module(MetricsModule.class).tasks());
        tasks.add(fixture.module(JvmModule.class).monitorTask());
        tasks.add(fixture.module(JvmModule.class).dumperTask());

        stopRegistry();

        assertGone(threads);
        assertEquals(Collections.emptyList(), tracer.getOutputs());
        for (TaskHandle t : tasks) {
            assertTrue(t.isCancelled());
        }
        assertEquals(404, httpGet(httpPort, "/metrics"));
    }

    private static Set<String> set(String... items) {
        return new HashSet<String>(Arrays.asList(items));
    }

    /** Modules {@code init} creates for each flag of its script (each on alone, the others off). */
    @Test(timeout = 60000)
    public void initCreatesModulesByFlags() throws Exception {
        String[][] cases = {
            {"", "init,jvm"},
            {"zabbix", "init,zabbix,jvm"},
            {"zabbix.active", "init,zabbix,jvm"},
            {"tracer", "init,tracer,jvm"},
            {"influxdb", "init,metrics,tracer,jvm"},
            {"opentsdb", "init,metrics,tracer,jvm"},
            {"graphite", "init,metrics,tracer,jvm"},
            {"prometheus", "init,metrics,tracer,jvm"},
            {"prometheus.push", "init,metrics,tracer,jvm"},
        };
        String[] flags = {"zabbix", "zabbix.active", "tracer", "influxdb", "opentsdb", "graphite", "prometheus",
            "prometheus.push"};
        int closed = freePort();
        for (String[] c : cases) {
            InstrumentFixture.Builder b = InstrumentFixture.builder().modules("init")
                .prop("zabbix.listen.addr", "127.0.0.1")
                .prop("zabbix.listen.port", String.valueOf(freePort()))
                .prop("zabbix.active.server.addr", "127.0.0.1:" + closed)
                .prop("tracer.net", "no")
                .prop("influxdb.url", "http://127.0.0.1:" + closed)
                .prop("opentsdb.url", "http://127.0.0.1:" + closed)
                .prop("graphite.addr", "127.0.0.1:" + closed)
                .prop("prometheus.push.url", "http://127.0.0.1:" + closed);
            for (String f : flags) {
                b.prop(f, f.equals(c[0]) ? "yes" : "no");
            }
            try (InstrumentFixture f = b.start()) {
                assertEquals("flag '" + c[0] + "'", set(c[1].split(",")), new HashSet<String>(f.createdModules()));
                assertEquals("flag '" + c[0] + "'", 0, f.configErrors());
            }
        }
    }

    @Test(timeout = 30000)
    public void restartGivesTheSameOutputsAndOneHiccupMeter() throws Exception {
        Set<Thread> before = alive();
        fixture = InstrumentFixture.builder().modules("init")
            .tracer(true)
            .prop("tracer.net", "yes")
            .prop("tracer.net.http.url", "http://127.0.0.1:" + freePort())
            .start();
        Tracer tracer = fixture.agent().getTracer();
        int outputs = tracer.getOutputs().size();
        assertEquals(1, outputs);
        List<Thread> first = started(before, "ZORKA-hiccup-meter", "ZORKA-ZORKA-CBOR-OUTPUT");

        fixture.agent().getModuleManager().start();

        assertGone(first);
        assertEquals(outputs, tracer.getOutputs().size());
        int hiccups = 0;
        for (Thread t : alive()) {
            if (!before.contains(t) && "ZORKA-hiccup-meter".equals(t.getName())) {
                hiccups++;
            }
        }
        assertEquals(1, hiccups);
    }

    /** Ports in other packages see only JDK and Extension API types in the public signatures of these Modules. */
    @Test
    public void modulesExposeOnlyJdkAndApiTypes() {
        List<String> bad = new ArrayList<String>();
        for (Class<?> c : new Class<?>[]{InitModule.class, JvmModule.class, ZabbixModule.class, TracerModule.class,
            MetricsModule.class}) {
            for (Constructor<?> k : c.getDeclaredConstructors()) {
                if (Modifier.isPublic(k.getModifiers())) {
                    for (Class<?> t : k.getParameterTypes()) {
                        check(bad, c.getSimpleName() + ".<init>", t);
                    }
                }
            }
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isPublic(m.getModifiers()) && !m.isSynthetic()) {
                    check(bad, c.getSimpleName() + "." + m.getName(), m.getReturnType());
                    for (Class<?> t : m.getParameterTypes()) {
                        check(bad, c.getSimpleName() + "." + m.getName(), t);
                    }
                }
            }
        }
        assertEquals(Collections.emptyList(), bad);
    }

    private static void check(List<String> bad, String where, Class<?> t) {
        while (t.isArray()) {
            t = t.getComponentType();
        }
        String n = t.getName();
        if (!t.isPrimitive() && !n.startsWith("java.") && !n.startsWith("com.jitlogic.zorka.api.")) {
            bad.add(where + ": " + n);
        }
    }
}
