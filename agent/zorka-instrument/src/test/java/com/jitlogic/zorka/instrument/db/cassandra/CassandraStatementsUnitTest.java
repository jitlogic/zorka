package com.jitlogic.zorka.instrument.db.cassandra;

import com.datastax.oss.driver.api.core.ConsistencyLevel;
import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.DefaultConsistencyLevel;
import com.datastax.oss.driver.api.core.cql.BatchableStatement;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.datastax.oss.driver.internal.core.cql.DefaultBatchStatement;
import com.datastax.oss.driver.internal.core.cql.DefaultBoundStatement;
import com.datastax.oss.driver.internal.core.cql.DefaultPreparedStatement;
import com.datastax.oss.driver.internal.core.cql.DefaultSimpleStatement;
import com.jitlogic.zorka.core.dyn.DynImpl;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** What {@link CassandraStatements} reads of the driver's statements. */
public class CassandraStatementsUnitTest {

    private static final String INSERT = "INSERT INTO items (id, v) VALUES (?, ?)";
    private static final String SELECT = "SELECT v FROM items WHERE id = ?";
    private static final CqlIdentifier SESSION = CqlIdentifier.fromInternal("session_ks");

    private final CassandraStatements statements = new CassandraStatements(DynImpl.instance());

    private Map<String, Object> read(Object statement, Object sessionKeyspace) {
        Map<String, Object> rec = new HashMap<String, Object>();
        statements.read(statement, sessionKeyspace, rec);
        return rec;
    }

    private Map<String, String> params(Object statement) {
        final Map<String, String> ret = new LinkedHashMap<String, String>();
        statements.params(statement).forEach(ret::put);
        return ret;
    }

    private static DefaultSimpleStatement simple(String cql, String keyspace, ConsistencyLevel level) {
        return new DefaultSimpleStatement(cql, Collections.<Object>emptyList(),
            Collections.<CqlIdentifier, Object>emptyMap(), keyspace, level);
    }

    private static PreparedStatement insert() {
        return new DefaultPreparedStatement(INSERT, "e2e", "items", null);
    }

    private static DefaultBoundStatement bound(Object... values) {
        return new DefaultBoundStatement(insert(), null, values);
    }

    @Test
    public void aSimpleStatementGivesItsCqlAndTheSessionKeyspace() {
        Map<String, Object> r = read(new DefaultSimpleStatement(SELECT, 1), SESSION);

        assertEquals(SELECT, r.get("db.query.text"));
        assertEquals("SELECT", r.get("db.operation.name"));
        assertEquals("session_ks", r.get("db.namespace"));
        assertNull("the table is not parsed from the CQL", r.get("db.collection.name"));
        assertNull(r.get("db.operation.batch.size"));
        assertNull(r.get("cassandra.consistency.level"));
    }

    @Test
    public void theStatementsOwnKeyspaceAndConsistencyLevelWin() {
        Map<String, Object> r = read(simple(SELECT, "own_ks", DefaultConsistencyLevel.LOCAL_QUORUM), SESSION);

        assertEquals("own_ks", r.get("db.namespace"));
        assertEquals("local_quorum", r.get("cassandra.consistency.level"));
    }

    @Test
    public void withoutAnyKeyspaceThereIsNoNamespace() {
        assertNull(read(simple(SELECT, null, null), null).get("db.namespace"));
    }

    @Test
    public void aBoundStatementGivesThePreparedCqlAndTheTableOfItsVariables() {
        Map<String, Object> r = read(bound(1, "a"), SESSION);

        assertEquals(INSERT, r.get("db.query.text"));
        assertEquals("INSERT", r.get("db.operation.name"));
        assertEquals("e2e", r.get("db.namespace"));
        assertEquals("items", r.get("db.collection.name"));
    }

    @Test
    public void aBoundStatementWithoutVariablesTakesTheTableOfItsResult() {
        PreparedStatement all = new DefaultPreparedStatement("SELECT * FROM items", "e2e", null, "items");

        Map<String, Object> r = read(new DefaultBoundStatement(all, "own_ks"), SESSION);

        assertEquals("items", r.get("db.collection.name"));
        assertEquals("own_ks", r.get("db.namespace"));
    }

    @Test
    public void aBoundStatementWithoutColumnsHasTheSessionKeyspaceAndNoTable() {
        PreparedStatement use = new DefaultPreparedStatement("TRUNCATE items", "e2e", null, null);

        Map<String, Object> r = read(new DefaultBoundStatement(use, null), SESSION);

        assertEquals("session_ks", r.get("db.namespace"));
        assertNull(r.get("db.collection.name"));
    }

    private Map<String, Object> batch(BatchableStatement<?>... children) {
        return read(new DefaultBatchStatement(children), SESSION);
    }

    @Test
    public void aBatchOfOneOperationNamesItAndHasNoText() {
        Map<String, Object> r = batch(bound(1, "a"), new DefaultSimpleStatement("insert into other (id) values (1)"));

        assertEquals("BATCH INSERT", r.get("db.operation.name"));
        assertEquals(2, r.get("db.operation.batch.size"));
        assertNull(r.get("db.query.text"));
        assertNull(r.get("db.collection.name"));
        assertEquals("session_ks", r.get("db.namespace"));
    }

    @Test
    public void aMixedOrEmptyBatchIsJustABatch() {
        assertEquals("BATCH", batch(bound(1, "a"), new DefaultSimpleStatement("DELETE FROM items WHERE id = 1"))
            .get("db.operation.name"));
        Map<String, Object> empty = batch();
        assertEquals("BATCH", empty.get("db.operation.name"));
        assertEquals(0, empty.get("db.operation.batch.size"));
    }

    @Test
    public void anyOtherStatementIsOther() {
        Map<String, Object> r = read(new Object(), SESSION);

        assertEquals("other", r.get("db.operation.name"));
        assertNull(r.get("db.query.text"));
        assertEquals("other", read(null, null).get("db.operation.name"));
    }

    @Test
    public void positionalValuesAreKeyedByIndex() {
        Map<String, String> expected = new LinkedHashMap<String, String>();
        expected.put("db.query.parameter.0", "7");
        expected.put("db.query.parameter.1", "null");

        assertEquals(expected, params(new DefaultSimpleStatement(INSERT, 7, null)));
    }

    @Test
    public void namedValuesAreKeyedByName() {
        DefaultSimpleStatement s = new DefaultSimpleStatement("SELECT v FROM items WHERE id = :key",
            Collections.<Object>emptyList(),
            Collections.<CqlIdentifier, Object>singletonMap(CqlIdentifier.fromInternal("key"), "k1"), null, null);

        assertEquals(Collections.singletonMap("db.query.parameter.key", "k1"), params(s));
    }

    @Test
    public void boundValuesAreDecodedOnlyWhenSet() {
        DefaultBoundStatement s = bound(DefaultBoundStatement.UNSET, "a");

        assertEquals(Collections.singletonMap("db.query.parameter.1", "a"), params(s));
        assertEquals(1, s.decoded());
    }

    @Test
    public void atMost32ValuesOf256CharactersAreRead() {
        char[] text = new char[300];
        Arrays.fill(text, 'x');
        Object[] values = new Object[40];
        Arrays.fill(values, new String(text));
        DefaultBoundStatement s = bound(values);

        Map<String, String> p = params(s);

        assertEquals(32, p.size());
        assertEquals(256, p.get("db.query.parameter.31").length());
        assertEquals("a value that would be dropped is not decoded", 32, s.decoded());
        assertEquals(32, params(new DefaultSimpleStatement(INSERT, values)).size());
    }

    @Test
    public void aBatchHasNoParameters() {
        DefaultBoundStatement child = bound(1, "a");

        assertEquals(0, params(new DefaultBatchStatement(child)).size());
        assertEquals(0, child.decoded());
    }
}
