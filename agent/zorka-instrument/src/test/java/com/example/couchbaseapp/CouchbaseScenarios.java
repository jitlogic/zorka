package com.example.couchbaseapp;

import com.couchbase.client.core.Core;
import com.couchbase.client.core.api.query.CoreQueryContext;
import com.couchbase.client.core.api.query.CoreQueryOptions;
import com.couchbase.client.core.classic.query.ClassicCoreQueryOps;
import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.JsonNode;
import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.node.ArrayNode;
import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.node.ObjectNode;
import com.couchbase.client.core.deps.com.fasterxml.jackson.databind.node.ValueNode;
import com.couchbase.client.core.error.CouchbaseException;
import com.couchbase.client.core.io.CollectionIdentifier;
import com.couchbase.client.core.msg.BaseRequest;
import com.couchbase.client.core.msg.CancellationReason;
import com.couchbase.client.core.msg.RequestContext;
import com.couchbase.client.core.msg.Response;
import com.couchbase.client.core.msg.ResponseStatus;
import com.couchbase.client.core.msg.kv.BaseKeyValueRequest;
import com.couchbase.client.core.msg.query.QueryRequest;
import com.couchbase.client.core.util.HostAndPort;
import org.springframework.data.couchbase.core.ExecutableFindByIdOperationSupport;
import org.springframework.data.couchbase.core.ExecutableUpsertByIdOperationSupport;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Couchbase SDK calls through the fakes, as the SDK's API layer makes them; the test reaches them through
 * {@code TransformingLoader.call} and holds requests as plain objects. The class also plays the server: it completes
 * requests, always on a thread of its own, as the SDK's I/O threads do.
 */
public final class CouchbaseScenarios {

    /** The document id in every message of {@link #failure}. */
    public static final String KEY = "secret-key-1";

    private static final Core CORE = new Core();

    private CouchbaseScenarios() {
    }

    /** A key-value request on the default collection of a bucket. */
    public static Object kv(String name, String bucket) {
        return new BaseKeyValueRequest(name, CollectionIdentifier.fromDefault(bucket));
    }

    /** A key-value request on a collection; a null scope or collection is an empty {@code Optional}. */
    public static Object kv(String name, String bucket, String scope, String collection) {
        return new BaseKeyValueRequest(name,
            new CollectionIdentifier(bucket, Optional.ofNullable(scope), Optional.ofNullable(collection)));
    }

    /** A {@code get} whose other members throw. */
    public static Object hostile() {
        return new BaseKeyValueRequest("get", null) {
            @Override
            public CollectionIdentifier collectionIdentifier() {
                throw new IllegalStateException("collectionIdentifier");
            }

            @Override
            public RequestContext context() {
                throw new IllegalStateException("context");
            }
        };
    }

    /** A request of the SDK itself, without a collection. */
    public static Object internal(String name) {
        return new BaseKeyValueRequest(name, null);
    }

    /**
     * The request of a query, as the API layer builds it.
     *
     * @param params parameter values: a {@code Map} (named), a {@code List} (positional) or null; a nested {@code Map}
     *               or {@code List} is a nested node
     * @param legacy built by core-io 2.4, else by 3.13
     */
    public static Object query(String statement, String bucket, String scope, Object params, boolean legacy) {
        return new ClassicCoreQueryOps().request(statement, new Options(params), new CoreQueryContext(bucket, scope),
            legacy);
    }

    /** The execution of a prepared query. */
    public static Object toExecute(Object request) {
        return ((QueryRequest) request).toExecuteRequest("prepared-1", null, null);
    }

    /** @return how often the parameters of any query were read */
    public static int parameterReads() {
        return Options.READS.get();
    }

    /** Query options that count how often their parameters are read. */
    private static final class Options implements CoreQueryOptions {

        static final AtomicInteger READS = new AtomicInteger();

        private final JsonNode params;

        Options(Object params) {
            this.params = params != null ? node(params) : null;
        }

        private static JsonNode node(Object value) {
            if (value instanceof Map) {
                ObjectNode ret = new ObjectNode();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                    ret.set((String) e.getKey(), node(e.getValue()));
                }
                return ret;
            } else if (value instanceof List) {
                ArrayNode ret = new ArrayNode();
                for (Object v : (List<?>) value) {
                    ret.add(node(v));
                }
                return ret;
            }
            return new ValueNode(value);
        }

        @Override
        public ObjectNode namedParameters() {
            READS.incrementAndGet();
            return params instanceof ObjectNode ? (ObjectNode) params : null;
        }

        @Override
        public ArrayNode positionalParameters() {
            READS.incrementAndGet();
            return params instanceof ArrayNode ? (ArrayNode) params : null;
        }
    }

    public static void send(Object request) {
        CORE.send((BaseRequest<?>) request);
    }

    /** Sends a request again as the SDK's retry does: the same object, on a timer thread. */
    public static void resend(Object request) {
        onOtherThread("cb-timer", () -> CORE.send((BaseRequest<?>) request, false));
    }

    /** Sends a request through a core that fails it at once with {@code error}. */
    public static void sendFailing(Object request, Throwable error) {
        Core core = new Core();
        core.failInSend = error;
        core.send((BaseRequest<?>) request);
    }

    /** Runs SDK calls inside a call of {@code CouchbaseTemplate}'s operation {@code findById} or {@code upsertById}. */
    public static void template(String operation, Runnable sdkCalls) {
        ("findById".equals(operation) ? new ExecutableFindByIdOperationSupport().operation()
            : new ExecutableUpsertByIdOperationSupport().operation()).one(sdkCalls);
    }

    public static void dispatch(Object request, String host, int port) {
        ((BaseRequest<?>) request).context().lastDispatchedTo(new HostAndPort(host, port));
    }

    @SuppressWarnings("unchecked")
    public static void succeed(Object request, String status) {
        Response response = () -> ResponseStatus.valueOf(status);
        onOtherThread("cb-io", () -> ((BaseRequest<Response>) request).succeed(response));
    }

    public static void fail(Object request, Throwable error) {
        onOtherThread("cb-io", () -> ((BaseRequest<?>) request).fail(error));
    }

    public static void cancel(Object request, String reason) {
        CancellationReason r = "TIMEOUT".equals(reason) ? CancellationReason.TIMEOUT : CancellationReason.SHUTDOWN;
        onOtherThread("cb-io", () -> ((BaseRequest<?>) request).cancel(r, e -> e));
    }

    /** @return an SDK exception; its message holds {@link #KEY} */
    public static Object failure() {
        return new CouchbaseException("Document not found {\"documentId\":\"" + KEY + "\"}");
    }

    /** @return the name of the status a request completed with, or the exception it failed with */
    public static Object result(Object request) {
        return ((BaseRequest<?>) request).response().handle((r, e) -> e != null ? e : r.status().name()).join();
    }

    private static void onOtherThread(String name, Runnable action) {
        Throwable[] thrown = new Throwable[1];
        Thread t = new Thread(() -> {
            try {
                action.run();
            } catch (Throwable e) {
                thrown[0] = e;
            }
        }, name);
        t.start();
        try {
            t.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (thrown[0] != null) {
            throw new IllegalStateException(thrown[0]);
        }
    }
}
