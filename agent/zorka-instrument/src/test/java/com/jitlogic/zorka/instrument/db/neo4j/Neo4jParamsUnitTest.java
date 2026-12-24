package com.jitlogic.zorka.instrument.db.neo4j;

import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Parameter values and the messages that quote them: only with {@code sql.params=yes}. */
public class Neo4jParamsUnitTest extends Neo4jTestBase {

    private static final String CREATE = "CREATE (n:T {k:$k, v:$v})";

    private static final String[] APIS = {"auto", "tx-rx", "a-auto", "a-tx"};

    private int runWith(String api, Map<String, Object> parameters) {
        return (Integer) call("runWithParameters", api, CREATE, parameters);
    }

    private static Map<String, Object> parameters() {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("k", 7);
        ret.put("v", SECRET);
        return ret;
    }

    private int parameterAttributes(TraceRecord span) {
        int ret = 0;
        for (Integer id : span.getAttrs().keySet()) {
            if (name(id).startsWith("db.query.parameter.")) {
                ret++;
            }
        }
        return ret;
    }

    @Test
    public void withoutSqlParamsNoValueIsRead() {
        start();

        for (String api : APIS) {
            assertEquals(api, 0, runWith(api, parameters()));
            assertEquals(api, 0, parameterAttributes(only()));
            assertNowhere(SECRET);
            out.clear();
        }
    }

    @Test
    public void sqlParamsPutsEachValueOnTheSpanByName() {
        start("sql.params", "yes");

        for (String api : APIS) {
            runWith(api, parameters());

            assertEquals(api, "7", attr(only(), "db.query.parameter.k"));
            assertEquals(api, SECRET, attr(only(), "db.query.parameter.v"));
            assertEquals(api, 2, parameterAttributes(only()));
            out.clear();
        }
        assertEquals(Collections.singletonMap("[neo4j, null, CREATE, null, neo-1]", 4L), series());
    }

    @Test
    public void theCapsOfLengthAndNumberHold() {
        start("sql.params", "yes");
        Map<String, Object> many = new LinkedHashMap<String, Object>();
        many.put("long", String.join("", Collections.nCopies(300, "x")));
        for (int i = 1; i < 40; i++) {
            many.put("p" + i, i);
        }

        // keys once, then a get and an asObject of each of 32 values
        assertEquals(1 + 2 * 32, runWith("auto", many));

        assertEquals(32, parameterAttributes(only()));
        assertEquals(256, ((String) attr(only(), "db.query.parameter.long")).length());
        assertEquals("31", attr(only(), "db.query.parameter.p31"));
        assertNull(attr(only(), "db.query.parameter.p32"));
    }

    @Test
    public void theMessageOfTheExceptionsOfTheDriverIsLeftOut() {
        start();

        run("auto", false, CREATE, "error");
        run("a-auto", false, CREATE, "error");
        call("failingRun", "tx", CREATE);

        assertEquals(3, spans().size());
        for (TraceRecord span : spans()) {
            SymbolicException e = (SymbolicException) span.getException();
            assertEquals(CLIENT_EXCEPTION, name(e.getClassId()));
            assertEquals("Neo.ClientError.Statement.SyntaxError", attr(span, "db.response.status_code"));
        }
        assertNowhere(SECRET);
    }

    @Test
    public void sqlParamsKeepsTheMessage() {
        start("sql.params", "yes");

        run("auto", false, CREATE, "error");

        SymbolicException e = (SymbolicException) only().getException();
        assertEquals("Invalid input near '" + SECRET + "'", e.getMessage());
    }
}
