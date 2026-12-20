package com.jitlogic.zorka.instrument.db;

import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/** {@link DbOperations}: the first-keyword rule of {@code db.operation.name}. */
public class DbOperationsUnitTest {

    private static final String[] KEYWORDS = {
        "SELECT", "INSERT", "UPDATE", "DELETE", "MERGE", "UPSERT", "REPLACE", "CALL", "EXEC", "EXECUTE", "VALUES",
        "CREATE", "ALTER", "DROP", "TRUNCATE", "RENAME", "COMMENT", "GRANT", "REVOKE", "BEGIN", "START", "COMMIT",
        "ROLLBACK", "SAVEPOINT", "RELEASE", "SET", "SHOW", "USE", "LOCK", "EXPLAIN", "DESCRIBE", "ANALYZE", "VACUUM",
        "COPY", "PRAGMA", "PREPARE", "BATCH", "MATCH", "RETURN", "UNWIND", "FOREACH", "LOAD", "INFER", "ADVISE",
        "BUILD",
    };

    private static final String[][] CASES = {
        {"SELECT", "select * from t"},
        {"SELECT", "SELECT 1"},
        {"SELECT", "Select a from b"},
        {"SELECT", "select*from t"},
        {"INSERT", "insert into t values (?)"},
        {"UPDATE", "update t set a = 1"},
        {"DELETE", "delete from t"},
        {"MERGE", "MERGE INTO t USING s ON (1=1)"},
        {"SELECT", "   \n\t select 1"},
        {"SELECT", "(select 1) union (select 2)"},
        {"SELECT", "((  select 1))"},
        {"SELECT", "/* a comment */ select 1"},
        {"SELECT", "/* one */ /* two */select 1"},
        {"SELECT", "-- a line comment\nselect 1"},
        {"UPDATE", "-- one\n  -- two\n /* three */ update t set a=1"},
        {"CALL", "{call p(?)}"},
        {"CALL", "{ call p(?, ?) }"},
        {"CALL", "{? = call f(?)}"},
        {"CALL", "{ ?=call f(?)}"},
        {"CALL", "call p(?)"},
        {"SELECT", "WITH x AS (SELECT a FROM t) SELECT * FROM x"},
        {"SELECT", "with recursive r(n) as (select 1 union all select n + 1 from r) select n from r"},
        {"INSERT", "WITH x AS (SELECT a FROM t) INSERT INTO u SELECT * FROM x"},
        {"DELETE", "WITH x AS (SELECT 'select' AS s) DELETE FROM t"},
        {"UPDATE", "with \"select\" as (select 1) update t set a = 1"},
        {"SELECT", "WITH a AS (SELECT 1), b AS (SELECT 2) /* insert */ SELECT * FROM a, b"},
        {"MATCH", "OPTIONAL MATCH (n) RETURN n"},
        {"MATCH", "MATCH (n:Person) RETURN n"},
        {"DELETE", "DETACH DELETE n"},
        {"RETURN", "WITH 1 AS x RETURN x"},
        {"MATCH", "with $p as p match (n {id: p}) return n"},
        {"UNWIND", "UNWIND $list AS x CREATE (n {v: x})"},
        {"BATCH", "BEGIN UNLOGGED BATCH INSERT INTO t (a) VALUES (1); APPLY BATCH"},
        {"BATCH", "begin counter batch update t set c = c + 1 where k = 1; apply batch"},
        {"BATCH", "BEGIN BATCH INSERT INTO t (a) VALUES (1); APPLY BATCH"},
        {"BEGIN", "BEGIN TRANSACTION"},
        {"BEGIN", "begin"},
        {"UPSERT", "UPSERT INTO `bucket` (KEY, VALUE) VALUES ('k', {})"},
        {"INFER", "INFER `bucket`"},
        {"SELECT", "WITH x AS (SELECT 1) SELECT x FROM x"},
        {"MATCH", "WITH n.start AS s MATCH (m) RETURN m"},
        {"SELECT", "WITH comment AS (SELECT 1) SELECT * FROM comment"},
        {"SELECT", "WITH RECURSIVE merge(n) AS (SELECT 1) SELECT n FROM merge"},
        {"SELECT", "WITH a AS (SELECT 1), merge AS (SELECT 2) SELECT * FROM a, merge"},
        {"MATCH", "WITH * MATCH (n) RETURN n"},
        {"other", "frobnicate the table"},
        {"other", ""},
        {"other", "   "},
        {"other", "/* only a comment */"},
        {"other", "-- only a comment"},
        {"other", "/* unterminated"},
        {"other", "{ ? = notcall f }"},
        {"other", "OPTIONAL frob"},
        {"other", "WITH x AS (SELECT 1)"},
        {"other", "selection from t"},
        {"other", "123 select"},
    };

    @Test
    public void cases() {
        for (String[] c : CASES) {
            assertEquals(c[1], c[0], DbOperations.of(c[1]));
        }
        assertSame(DbOperations.OTHER, DbOperations.of(null));
        assertEquals("other", DbOperations.OTHER);
    }

    @Test
    public void everyKeywordInLowerAndMixedCase() {
        for (String k : KEYWORDS) {
            String lower = k.toLowerCase(Locale.ROOT);
            String mixed = Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
            assertEquals(k, DbOperations.of(k + " x"));
            assertEquals(k, DbOperations.of(lower + " x"));
            assertEquals(k, DbOperations.of(mixed));
        }
    }

    @Test
    public void withBeyondTheBoundIsOther() {
        StringBuilder sb = new StringBuilder("WITH x AS (SELECT ");
        while (sb.length() < 4100) {
            sb.append("a, ");
        }
        sb.append("b) SELECT * FROM x");
        assertEquals("other", DbOperations.of(sb.toString()));
        StringBuilder spaces = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            spaces.append(' ');
        }
        assertEquals("other", DbOperations.of(spaces + "select 1"));
    }

    @Test
    public void longStatement() {
        StringBuilder sb = new StringBuilder("insert into t values ");
        while (sb.length() < 10240) {
            sb.append("(1, 'x'), ");
        }
        sb.append("(2, 'y')");
        assertEquals("INSERT", DbOperations.of(sb.toString()));
        assertEquals("SELECT", DbOperations.of("WITH x AS (SELECT 1) SELECT " + sb));
    }

    @Test
    public void sameInstanceForEqualInput() {
        assertSame(DbOperations.of("select 1"), DbOperations.of(new String("SELECT 2")));
        assertSame(DbOperations.of("{call p}"), DbOperations.of("{call p}"));
        assertSame(DbOperations.of("frob"), DbOperations.of("frob"));
        assertSame(DbOperations.batch("INSERT"), DbOperations.batch("INSERT"));
    }

    @Test
    public void batches() {
        assertEquals("BATCH INSERT", DbOperations.batch("INSERT"));
        assertEquals("BATCH UPDATE", DbOperations.batch(DbOperations.of("update t set a = ?")));
        assertEquals("BATCH", DbOperations.batch(null));
        assertEquals("BATCH", DbOperations.batch("other"));
        assertEquals("COMMIT", DbOperations.COMMIT);
        assertEquals("ROLLBACK", DbOperations.ROLLBACK);
        assertEquals("BATCH", DbOperations.BATCH);
    }
}
