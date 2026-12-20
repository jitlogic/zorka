package com.jitlogic.zorka.instrument.libs.webflux;

import org.junit.Test;

import static org.junit.Assert.*;

/** Reactor Netty server gauges: loop group pending tasks and accepted server connections per port. */
public class WebFluxGaugesUnitTest extends WebFluxTestBase {

    private Object group(String prefix, int... pending) throws Exception {
        return app.loadClass("com.example.webflux.FakeLoopGroup").getConstructor(String.class, int[].class)
            .newInstance(prefix, pending);
    }

    private void pending(Object group, int index, int n) throws Exception {
        group.getClass().getMethod("pending", int.class, int.class).invoke(group, index, n);
    }

    private double gauge(String key) {
        Object v = zabbix(key);
        return v instanceof Number ? ((Number) v).doubleValue() : Double.NaN;
    }

    @Test
    public void pendingTasksAreSummedPerLoopGroupNamedByItsThreads() throws Exception {
        start();
        Object server = group("reactor-http-nio", 2, 3);
        Object unstarted = group(null, 7);
        call("serverLoops", server, unstarted);

        assertEquals(5.0, gauge("netty.eventloops.value[reactor-http-nio]"), 0.0);
        pending(server, 1, 0);
        assertEquals(2.0, gauge("netty.eventloops.value[reactor-http-nio]"), 0.0);
        String disc = String.valueOf(zabbix("netty.eventloops.discovery"));
        assertTrue(disc, disc.contains("reactor-http-nio"));
    }

    @Test
    public void sharedLoopsAreCountedOnce() throws Exception {
        start();
        Object loops = group("reactor-http-nio", 4);
        call("serverLoops", loops, loops);

        assertEquals(4.0, gauge("netty.eventloops.value[reactor-http-nio]"), 0.0);
    }

    @Test
    public void acceptedConnectionsAreCountedPerPortUntilTheyClose() {
        start();
        Object[] chs = new Object[5];
        for (int i = 0; i < 5; i++) {
            chs[i] = call("accept", 18080);
        }
        assertEquals(5.0, gauge("netty.server.connections.value[18080]"), 0.0);

        Object client = app.call("com.example.webflux.WebFluxScenarios", "accept", 18081);
        call("inactive", client);
        for (Object ch : chs) {
            call("inactive", ch);
        }
        call("inactive", chs[0]);
        assertEquals(0.0, gauge("netty.server.connections.value[18080]"), 0.0);
        assertEquals(0.0, gauge("netty.server.connections.value[18081]"), 0.0);
    }
}
