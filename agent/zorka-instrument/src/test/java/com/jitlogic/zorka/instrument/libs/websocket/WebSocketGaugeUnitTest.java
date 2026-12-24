package com.jitlogic.zorka.instrument.libs.websocket;

import org.junit.Test;

import java.lang.ref.WeakReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The session gauge of {@code libs/websocket} through the Module (AC 2): servlet sessions counted at the outermost
 * {@code afterConnectionEstablished}, reactive ones at their adapter's constructor; closed and collected sessions
 * leave the count at the next collection.
 */
public class WebSocketGaugeUnitTest extends WebSocketTestBase {

    private Object connect(String chain, String uri) {
        return app.call(WebSocketFixture.APP, "connect", chain, uri);
    }

    private Object reactive(String uri) {
        return app.call(WebSocketFixture.APP, "reactiveSession", uri);
    }

    private void close(Object session) {
        app.call(WebSocketFixture.APP, "close", session);
    }

    private long zabbix() {
        Object v = f.zabbix("websocket.sessions.value");
        return v instanceof Number ? ((Number) v).longValue() : -1L;
    }

    @Test
    public void closedAndCollectedSessionsLeaveTheCount() {
        start();
        Object plain = connect("spring", "/ws/echo");
        Object sockJs = connect("sockjs:spring", "/sockjs/000/abc/websocket");
        Object stomp = connect("stomp", "/stomp");
        Object r1 = reactive("/ws/echo");
        Object r2 = reactive("/ws/echo");

        assertEquals(5.0, gauge(), 0.0);
        assertEquals(5L, zabbix());

        close(plain);
        close(r1);
        WeakReference<Object> gone = new WeakReference<Object>(stomp);
        stomp = null;
        collect(gone);

        assertEquals(2.0, gauge(), 0.0);
        assertEquals(2L, zabbix());

        close(sockJs);
        close(r2);
        assertEquals(0.0, gauge(), 0.0);
        assertEquals(0L, zabbix());
    }

    @Test
    public void sockJsSessionIsCountedOnce() {
        start();
        Object s = connect("sockjs:stomp", "/sockjs/000/abc/websocket");

        assertEquals(1.0, gauge(), 0.0);
        close(s);
        assertEquals(0.0, gauge(), 0.0);
    }

    @Test
    public void sessionsOfSpringsWebSocketClientsAreNotCounted() {
        start();
        Object client = connect("client:plain", "ws://other.example/feed");
        Object reactiveClient = app.call(WebSocketFixture.APP, "reactiveClientSession", "ws://other.example/feed");
        assertEquals(0.0, gauge(), 0.0);

        Object server = connect("spring", "/ws/echo");
        Object xhr = connect("xhr:spring", "/sockjs/000/abc/xhr_streaming");
        Object reactiveServer = reactive("/ws/echo");
        assertEquals(3.0, gauge(), 0.0);
        assertEquals(3.0, gauge(), 0.0);

        for (Object s : new Object[]{client, reactiveClient, server, xhr, reactiveServer}) {
            close(s);
        }
        assertEquals(0.0, gauge(), 0.0);
    }

    @Test
    public void sessionsOfSpringsJettyWebSocketClientAreNotCounted() {
        start();
        Object client = connect("jettyClient:plain", "ws://other.example/feed");
        assertEquals(0.0, gauge(), 0.0);

        Object server = connect("spring", "/ws/echo");
        assertEquals(1.0, gauge(), 0.0);

        close(client);
        close(server);
        assertEquals(0.0, gauge(), 0.0);
    }

    private static void collect(WeakReference<Object> ref) {
        for (int i = 0; i < 100 && ref.get() != null; i++) {
            System.gc();
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        assertNull("not collected", ref.get());
    }
}
