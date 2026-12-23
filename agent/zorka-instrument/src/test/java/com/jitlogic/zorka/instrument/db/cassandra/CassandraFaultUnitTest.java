package com.jitlogic.zorka.instrument.db.cassandra;

import com.datastax.oss.driver.api.core.ConsistencyLevel;
import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.cql.BatchStatement;
import com.datastax.oss.driver.api.core.cql.BoundStatement;
import com.datastax.oss.driver.api.core.cql.SimpleStatement;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.AbstractList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Driver objects that fail or have unexpected types, on a request that does begin a Span: the Span has the attributes
 * that are left and is still ended and counted once. {@code FaultInjectionUnitTest} covers faulty processors.
 */
public class CassandraFaultUnitTest extends CassandraTestBase {

    /** Stands for {@code CqlRequestHandler}: the fields the Probes read. */
    @SuppressWarnings("unused")
    private static final class Handler {
        private final Object initialStatement;
        private final Object keyspace;

        Handler(Object initialStatement, Object keyspace) {
            this.initialStatement = initialStatement;
            this.keyspace = keyspace;
        }
    }

    /** A list that has a size but fails when it is read. */
    private static final class FailingList extends AbstractList<Object> {
        @Override
        public Object get(int index) {
            throw new IllegalStateException("fault");
        }

        @Override
        public int size() {
            return 3;
        }
    }

    @Before
    public void withParams() {
        restart(true, "sql.params", "yes");
    }

    /** A statement of the driver interface whose every method throws. */
    private static Object throwing(Class<?> iface) {
        return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                throw new IllegalStateException("fault");
            }
        });
    }

    private TraceRecord requestOf(Object statement, Object keyspace, Object call) {
        out.clear();
        Object handler = new Handler(statement, keyspace);
        Map<String, Object> begin = new HashMap<String, Object>();
        begin.put("THIS", handler);
        f.run("CASSANDRA_REQUEST", begin, SpyLib.ON_ENTER);
        Map<String, Object> end = new HashMap<String, Object>();
        end.put("THIS", handler);
        end.put("CALL", call);
        f.run("CASSANDRA_RESULT", end, SpyLib.ON_ENTER);
        return onlySpan();
    }

    @Test
    public void statementsThatThrowStillGiveOneSpan() {
        TraceRecord simple = requestOf(throwing(SimpleStatement.class), null, null);
        assertEquals("other", attr(simple, "db.operation.name"));
        assertNull(attr(simple, "db.query.text"));

        assertEquals("other", attr(requestOf(throwing(BoundStatement.class), null, null), "db.operation.name"));
        assertEquals("BATCH", attr(requestOf(throwing(BatchStatement.class), null, null), "db.operation.name"));
        assertEquals(2, series().size());
        assertEquals(Long.valueOf(2), series().get("[cassandra, null, other, null, null]"));
        assertEquals(Long.valueOf(1), series().get("[cassandra, null, BATCH, null, null]"));
    }

    @Test
    public void unexpectedTypesGiveTheAttributesThatAreLeft() {
        TraceRecord span = requestOf("not a statement", "not an identifier", "not a callback");

        assertEquals("other", attr(span, "db.operation.name"));
        assertNull(attr(span, "db.namespace"));
        assertNull(attr(span, "server.address"));
        assertEquals("other", attr(requestOf(null, null, null), "db.operation.name"));
    }

    @Test
    public void valuesThatCannotBeReadAreLeftOut() {
        SimpleStatement s = new SimpleStatement() {
            @Override
            public String getQuery() {
                return "SELECT 1";
            }

            @Override
            public List<Object> getPositionalValues() {
                return new FailingList();
            }

            @Override
            public Map<CqlIdentifier, Object> getNamedValues() {
                return null;
            }

            @Override
            public CqlIdentifier getKeyspace() {
                return null;
            }

            @Override
            public ConsistencyLevel getConsistencyLevel() {
                return null;
            }
        };

        TraceRecord span = requestOf(s, null, null);

        assertEquals("SELECT 1", attr(span, "db.query.text"));
        assertNull(attr(span, "db.query.parameter.0"));
    }

    @Test
    public void aNullHandlerDoesNothing() {
        f.run("CASSANDRA_REQUEST", new HashMap<String, Object>(), SpyLib.ON_ENTER);
        f.run("CASSANDRA_RESULT", new HashMap<String, Object>(), SpyLib.ON_ENTER);
        f.run("CASSANDRA_ERROR", new HashMap<String, Object>(), SpyLib.ON_ENTER);

        assertEquals(0, spans().size());
        assertEquals(0, series().size());
    }
}
