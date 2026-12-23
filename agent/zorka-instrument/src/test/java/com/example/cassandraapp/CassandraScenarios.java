package com.example.cassandraapp;

import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.DefaultConsistencyLevel;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.datastax.oss.driver.api.core.cql.Statement;
import com.datastax.oss.driver.api.core.metadata.EndPoint;
import com.datastax.oss.driver.api.core.metadata.Node;
import com.datastax.oss.driver.api.core.servererrors.InvalidQueryException;
import com.datastax.oss.driver.internal.core.cql.CqlRequestHandler;
import com.datastax.oss.driver.internal.core.cql.DefaultBatchStatement;
import com.datastax.oss.driver.internal.core.cql.DefaultBoundStatement;
import com.datastax.oss.driver.internal.core.cql.DefaultPreparedStatement;
import com.datastax.oss.driver.internal.core.cql.DefaultSimpleStatement;
import com.datastax.oss.driver.internal.core.metadata.DefaultEndPoint;
import com.datastax.oss.driver.internal.core.metadata.SniEndPoint;
import org.springframework.data.cassandra.core.AsyncCassandraOperations;
import org.springframework.data.cassandra.core.CassandraOperations;
import org.springframework.data.cassandra.core.cql.AsyncCqlOperations;
import org.springframework.data.cassandra.core.cql.CqlOperations;

import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;

/**
 * Requests through the java-driver fakes; the tests reach them through {@code TransformingLoader.call} with JDK types
 * only.
 */
public final class CassandraScenarios {

    private static final InetSocketAddress ADDRESS = InetSocketAddress.createUnresolved("cass-1", 9042);
    private static final Node NODE = node(new DefaultEndPoint(ADDRESS));

    private CassandraScenarios() {
    }

    private static Node node(final EndPoint endPoint) {
        return new Node() {
            @Override
            public EndPoint getEndPoint() {
                return endPoint;
            }
        };
    }

    private static DefaultBoundStatement bound() {
        PreparedStatement insert =
            new DefaultPreparedStatement("INSERT INTO items (id, v) VALUES (?, ?)", "e2e", "items", null);
        return new DefaultBoundStatement(insert, null, 7, "secret");
    }

    private static Statement<?> statement(String kind) {
        switch (kind) {
            case "bound":
                return bound();
            case "batch":
                return new DefaultBatchStatement(bound(), bound());
            default:
                return new DefaultSimpleStatement("SELECT v FROM items WHERE id = ?",
                    Arrays.<Object>asList(7), Collections.<CqlIdentifier, Object>emptyMap(), null,
                    DefaultConsistencyLevel.LOCAL_QUORUM);
        }
    }

    /** One end of a request: {@code result}, {@code result-sni}, {@code error} or {@code error-no-node}. */
    private static void end(CqlRequestHandler h, String how) {
        switch (how) {
            case "result":
                h.answer(NODE);
                break;
            case "result-sni":
                h.answer(node(new SniEndPoint(ADDRESS)));
                break;
            case "error":
                h.fail(new InvalidQueryException("table missing_table does not exist"), NODE);
                break;
            case "error-no-node":
                h.fail(new IllegalStateException("no node"), null);
                break;
            default:
                throw new IllegalArgumentException(how);
        }
    }

    /**
     * One request that gets these ends in turn: inside the constructor, or after it on another thread.
     *
     * @return how many values of a bound statement were decoded
     */
    public static int request(String kind, boolean insideConstructor, String... ends) throws Exception {
        Statement<?> s = statement(kind);
        final CqlRequestHandler h = new CqlRequestHandler(s, CqlIdentifier.fromInternal("session_ks"), r -> {
            if (insideConstructor) {
                for (String e : ends) {
                    end(r, e);
                }
            }
        });
        if (!insideConstructor) {
            Thread io = new Thread(() -> {
                for (String e : ends) {
                    end(h, e);
                }
            }, "s0-io-1");
            io.start();
            io.join();
        }
        if (ends[0].startsWith("error") != h.handle().isCompletedExceptionally()) {
            throw new AssertionError("wrong outcome of " + Arrays.toString(ends));
        }
        return s instanceof DefaultBoundStatement ? ((DefaultBoundStatement) s).decoded() : 0;
    }

    private static void insertRow() {
        try {
            request("bound", false, "result");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** As {@code CqlTemplate}: the request is made inside {@code execute}. */
    public static final class CqlTemplate implements CqlOperations {

        /** A public constructor that makes a request: not a template operation. */
        public CqlTemplate(boolean request) {
            if (request) {
                insertRow();
            }
        }

        @Override
        public boolean execute(String cql) {
            if (cql == null) {
                throw new IllegalArgumentException("no CQL");
            }
            insertRow();
            return true;
        }
    }

    /** As {@code CassandraTemplate}, which works through a {@code CqlTemplate}. */
    public static final class CassandraTemplate implements CassandraOperations {

        private final CqlTemplate cql = new CqlTemplate(false);

        @Override
        public <T> T insert(T entity) {
            cql.execute(entity != null ? "INSERT" : null);
            return entity;
        }

        @Override
        public Object getConverter() {
            insertRow();
            return null;
        }
    }

    /** As {@code AsyncCqlTemplate}. */
    public static final class AsyncCqlTemplate implements AsyncCqlOperations {
        @Override
        public CompletableFuture<Boolean> execute(String cql) {
            insertRow();
            return CompletableFuture.completedFuture(true);
        }
    }

    /** As {@code AsyncCassandraTemplate}. */
    public static final class AsyncCassandraTemplate implements AsyncCassandraOperations {
        @Override
        public <T> CompletableFuture<T> insert(T entity) {
            new AsyncCqlTemplate().execute("INSERT");
            return CompletableFuture.completedFuture(entity);
        }
    }

    /** One request made through a template method (or the constructor or getter of one). */
    public static void template(String how) {
        switch (how) {
            case "CassandraOperations.insert":
                new CassandraTemplate().insert("item");
                break;
            case "AsyncCassandraOperations.insert":
                new AsyncCassandraTemplate().insert("item");
                break;
            case "CqlOperations.execute":
                new CqlTemplate(false).execute("INSERT");
                break;
            case "AsyncCqlOperations.execute":
                new AsyncCqlTemplate().execute("INSERT");
                break;
            case "failing insert":
                new CassandraTemplate().insert(null);
                break;
            case "getter":
                new CassandraTemplate().getConverter();
                break;
            case "constructor":
                new CqlTemplate(true);
                break;
            default:
                throw new IllegalArgumentException(how);
        }
    }
}
