package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.tracedata.MetricsRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixTraceOutput;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures;
import com.jitlogic.zorka.core.test.integ.support.FakeZabbixActiveServer;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * A trace whose {@code URI} attribute cannot be printed still goes out as a Zabbix item set,
 * and a printable {@code URI} keeps its key.
 */
public class ZabbixTraceOutputUriUnitTest {

    /** Exposes process() so that it runs on the test thread, against a fake Zabbix server. */
    private static class SyncZabbixOutput extends ZabbixTraceOutput {
        SyncZabbixOutput(SymbolRegistry symbols, int port) throws Exception {
            super(symbols, new MetricsRegistry(), "127.0.0.1", port, "test", 16, 1024, 1, 5000, 2, 1000, 0);
        }

        void processNow(List<SymbolicRecord> l) {
            process(l);
        }
    }

    private static TraceRecord traceWithUri(SymbolRegistry symbols, Object uri) {
        TraceRecord tr = new TraceRecord();
        tr.setClassId(symbols.symbolId("com.example.Frontend"));
        tr.setMethodId(symbols.symbolId("handle"));
        tr.setSignatureId(symbols.symbolId("()V"));
        tr.setMarker(new TraceMarker(tr, symbols.symbolId("trace"), 1L));
        tr.setAttr(symbols.symbolId("URI"), uri);
        return tr;
    }

    private static Object item(FakeZabbixActiveServer server, String key) throws Exception {
        Map<String, Object> item = server.awaitItem(key, 5000);
        assertNotNull("item not received: " + key, item);
        return item.get("value");
    }

    @Test(timeout = 10000)
    public void unprintableUriDoesNotStopTheOutput() throws Exception {
        SymbolRegistry symbols = new SymbolRegistry();
        Object hostile = new GlueFixtures.Hostile();
        try (FakeZabbixActiveServer server = new FakeZabbixActiveServer()) {
            SyncZabbixOutput out = new SyncZabbixOutput(symbols, server.port());
            out.processNow(Collections.<SymbolicRecord>singletonList(traceWithUri(symbols, hostile)));

            assertEquals("1", item(server, "frontends.<ERR: hostile>.calls"));
            assertEquals("0", item(server, "frontends.<ERR: hostile>.errors"));
            assertNotNull(server.awaitItem("frontends.<ERR: hostile>.time", 5000));
        }
    }

    @Test(timeout = 10000)
    public void printableUriKeepsItsKey() throws Exception {
        SymbolRegistry symbols = new SymbolRegistry();
        try (FakeZabbixActiveServer server = new FakeZabbixActiveServer()) {
            SyncZabbixOutput out = new SyncZabbixOutput(symbols, server.port());
            out.processNow(Collections.<SymbolicRecord>singletonList(traceWithUri(symbols, "/app/list")));

            assertNotNull(server.awaitItem("frontends./app/list.time", 5000));
            assertEquals("1", item(server, "frontends./app/list.calls"));
            assertEquals("0", item(server, "frontends./app/list.errors"));
        }
    }
}
