package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/** SQL++ queries: statement, namespace, and parameters only with {@code sql.params=yes}. */
public class CouchbaseQueryUnitTest extends CouchbaseTestBase {

    private static final String SQL = "SELECT d.* FROM `travel` d WHERE META(d).id = $id";
    private static final String PARAM = "db.query.parameter.";

    private Object query(Object params, boolean legacy) {
        return call("query", SQL, "travel", "_default", params, legacy);
    }

    /** The parameters of a Span, by key. */
    private Map<String, String> params(TraceRecord span) {
        Map<String, String> ret = new TreeMap<String, String>();
        for (Map.Entry<String, String> e : attrs(span).entrySet()) {
            if (e.getKey().startsWith(PARAM)) {
                ret.put(e.getKey().substring(PARAM.length()), e.getValue());
            }
        }
        return ret;
    }

    @Test
    public void aQueryIsASpanWithItsStatementAndOperation() {
        start();
        exchange(query(null, false), "SUCCESS");
        exchange(call("query", "/* x */ upsert into t values ($1)", null, null, null, false), "SUCCESS");
        exchange(call("query", "nonsense", "travel", null, null, false), "SUCCESS");

        assertEquals(map("db.system.name", "couchbase", "db.operation.name", "SELECT", "db.query.text", SQL,
            "db.namespace", "travel|_default", "server.address", "cb1", "server.port", "11210"),
            attrs(spans().get(0)));
        assertEquals("UPSERT", attr(spans().get(1), "db.operation.name"));
        assertNull("a query of the cluster", attr(spans().get(1), "db.namespace"));
        assertEquals("other", attr(spans().get(2), "db.operation.name"));
        assertEquals("travel", attr(spans().get(2), "db.namespace"));
        assertEquals(1L, zabbix("db.client.calls[couchbase,travel|_default,SELECT,,cb1]"));
        assertNoSpyErrors();
    }

    @Test
    public void withoutTheKeyNoParameterIsRead() {
        start();
        assertFalse(f.sdefs().containsKey("CB_QUERY_PARAMS"));
        for (boolean legacy : new boolean[]{true, false}) {
            exchange(query(Collections.singletonMap("id", KEY), legacy), "SUCCESS");
        }
        assertEquals(2, spans().size());
        assertEquals(0, call("parameterReads"));
        assertNowhere(KEY);
    }

    @Test
    public void namedParametersLoseTheirDollarInBothShapesOfTheSdk() {
        start("sql.params", "yes");
        Map<String, Object> params = new TreeMap<String, Object>();
        params.put("$id", "k1");
        params.put("n", 42);
        params.put("nested", Collections.singletonMap("a", "b"));
        for (boolean legacy : new boolean[]{true, false}) {
            exchange(query(params, legacy), "SUCCESS");
        }
        for (TraceRecord span : spans()) {
            assertEquals(map("id", "k1", "n", "42", "nested", "{\"a\":\"b\"}"), params(span));
        }
        assertEquals(2, spans().size());
        assertNoSpyErrors();
    }

    @Test
    public void positionalParametersHaveTheirIndex() {
        start("sql.params", "yes");
        exchange(query(Arrays.asList("a", 7, Arrays.asList(1, 2)), false), "SUCCESS");
        assertEquals(map("0", "a", "1", "7", "2", "[1, 2]"), params(only()));
    }

    @Test
    public void longValuesAreCutAndLongListsEndAt32() {
        start("sql.params", "yes");
        char[] c = new char[300];
        Arrays.fill(c, 'x');
        List<Object> values = new ArrayList<Object>(Collections.nCopies(40, "v"));
        values.set(0, new String(c));
        exchange(query(values, false), "SUCCESS");

        Map<String, String> params = params(only());
        assertEquals(32, params.size());
        assertEquals(256, params.get("0").length());
        assertEquals("v", params.get("31"));
    }

    @Test
    public void everyExecutionOfAPreparedQueryHasItsParameters() {
        start("sql.params", "yes");
        Object original = query(Collections.singletonMap("id", "k1"), false);
        exchange(call("toExecute", original), "SUCCESS");
        exchange(call("toExecute", original), "SUCCESS");
        assertEquals(2, spans().size());
        for (TraceRecord span : spans()) {
            assertEquals(map("id", "k1"), params(span));
        }
    }

    @Test
    public void parametersAreKeptOnlyUntilTheRequestIsSent() {
        start("sql.params", "yes");
        CouchbaseModule module = f.module(CouchbaseModule.class);
        Object query = query(Collections.singletonMap("id", "k1"), false);
        assertEquals(1, module.heldParameters());
        call("send", query);
        assertEquals(0, module.heldParameters());
        call("resend", query);
        call("succeed", query, "SUCCESS");
        assertEquals(map("id", "k1"), params(only()));

        query(null, false);
        assertEquals("nothing is kept for a query without parameters", 0, module.heldParameters());
    }
}
