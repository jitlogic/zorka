/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.db.DbMetrics;

import java.util.Collection;
import java.util.function.BiConsumer;

/**
 * What is known of one Elasticsearch call: what the nested Probes of a thread hand each other (see
 * {@link ElasticsearchProbes}), and all reading of the clients' objects, by name through {@link Dyn}, as both
 * low-level clients and every version of the Java client have them. A value that cannot be read is null; no method
 * throws. Only method, path, status, host, cluster name, endpoint id and counts are read: never an entity, a parameter,
 * another header, a message or a text form, which hold document ids, documents and search text.
 */
final class EsCall {

    private static final String LOW_LEVEL_9 = "co.elastic.clients.transport.rest5_client.low_level.";

    private static final TypeCheck ENDPOINT = TypeCheck.of("co.elastic.clients.transport.Endpoint");
    private static final TypeCheck BULK_REQUEST = TypeCheck.of("co.elastic.clients.elasticsearch.core.BulkRequest");
    private static final TypeCheck BULK_RESPONSE = TypeCheck.of("co.elastic.clients.elasticsearch.core.BulkResponse");
    private static final TypeCheck BULK_ITEM =
        TypeCheck.of("co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem");
    private static final TypeCheck ES_EXCEPTION =
        TypeCheck.of("co.elastic.clients.elasticsearch._types.ElasticsearchException");
    private static final TypeCheck TRANSPORT_EXCEPTION =
        TypeCheck.of("co.elastic.clients.transport.TransportException");
    private static final TypeCheck RESPONSE_8 = TypeCheck.of("org.elasticsearch.client.Response");
    private static final TypeCheck RESPONSE_9 = TypeCheck.of(LOW_LEVEL_9 + "Response");
    private static final TypeCheck RESPONSE_EXCEPTION_8 = TypeCheck.of("org.elasticsearch.client.ResponseException");
    private static final TypeCheck RESPONSE_EXCEPTION_9 = TypeCheck.of(LOW_LEVEL_9 + "ResponseException");

    private static final String CLUSTER_HEADER = "X-Found-Handling-Cluster";

    /** Endpoint id without {@code es/}; null for a call of the low-level client alone. */
    String operation;
    Integer batchSize;
    /** Method of Spring Data's template the call is made in. */
    String templateOperation;
    /** True under {@code Transport.performRequest}, whose Probe owns the Span. */
    boolean syncSpan;
    String method;
    String collection;
    String serverAddress;
    Integer serverPort;
    String namespace;
    Integer status;

    /** @return the operation of the call: the endpoint id, else the HTTP method */
    String operationName() {
        return operation != null ? operation : method;
    }

    /** Hands every Span attribute known of the call to {@code to}, by name ({@code error.type} is not one of them). */
    void attributes(BiConsumer<String, Object> to) {
        give(to, DbMetrics.OPERATION, operationName());
        give(to, "http.request.method", method);
        give(to, DbMetrics.COLLECTION, collection);
        give(to, DbMetrics.SERVER, serverAddress);
        give(to, "server.port", serverPort);
        give(to, DbMetrics.NAMESPACE, namespace);
        give(to, "db.response.status_code", status != null ? status.toString() : null);
        give(to, "db.operation.batch.size", batchSize);
        give(to, "spring.data.operation", templateOperation);
    }

    private static void give(BiConsumer<String, Object> to, String name, Object value) {
        if (value != null) {
            to.accept(name, value);
        }
    }

    /** Takes method and index from a request of either low-level client. */
    void request(Dyn dyn, Object request) {
        method = text(dyn.get(request, "method"));
        collection = collection(text(dyn.get(request, "endpoint")));
    }

    /** Takes status, server and cluster name from a response of either low-level client; nothing from another object. */
    void response(Dyn dyn, Object response) {
        boolean old = RESPONSE_8.is(response);
        if (!old && !RESPONSE_9.is(response)) {
            return;
        }
        status = number(old ? dyn.get(response, "statusLine", "statusCode") : dyn.get(response, "statusCode"));
        Object host = dyn.get(response, "host");
        serverAddress = text(dyn.get(host, "hostName"));
        Integer port = number(dyn.get(host, "port"));
        serverPort = port != null && port >= 0 ? port : null;
        namespace = text(dyn.call(response, "getHeader", CLUSTER_HEADER));
    }

    /** @return the id of an {@code Endpoint} without its {@code es/} prefix */
    static String operation(Dyn dyn, Object endpoint) {
        if (!ENDPOINT.is(endpoint)) {
            return null;
        }
        String id = text(dyn.call(endpoint, "id"));
        return id != null && id.startsWith("es/") ? id.substring(3) : id;
    }

    /**
     * @return the index (or comma-separated indices) a request path names: its first segment, unless that starts with
     *         {@code _} (an API of the cluster). Later segments hold document ids and are never taken.
     */
    static String collection(String path) {
        if (path == null) {
            return null;
        }
        int from = path.startsWith("/") ? 1 : 0;
        int to = from;
        while (to < path.length() && path.charAt(to) != '/' && path.charAt(to) != '?') {
            to++;
        }
        return to == from || path.charAt(from) == '_' ? null : path.substring(from, to);
    }

    /** @return the operations of a {@code BulkRequest} of two or more */
    static Integer batchSize(Dyn dyn, Object request) {
        if (!BULK_REQUEST.is(request)) {
            return null;
        }
        Object operations = dyn.call(request, "operations");
        try {
            int size = operations instanceof Collection ? ((Collection<?>) operations).size() : 0;
            return size >= 2 ? size : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** @return the items with an error of a {@code BulkResponse} that says it has errors */
    static Integer failedItems(Dyn dyn, Object response) {
        if (!BULK_RESPONSE.is(response) || !Boolean.TRUE.equals(dyn.call(response, "errors"))) {
            return null;
        }
        int failed = 0;
        try {
            for (Object item : dyn.each(dyn.call(response, "items"))) {
                if (BULK_ITEM.is(item) && dyn.call(item, "error") != null) {
                    failed++;
                }
            }
        } catch (RuntimeException e) {
            return null;
        }
        return failed > 0 ? failed : null;
    }

    /** @return the low-level response a {@code ResponseException} of either client holds; null for another object */
    static Object responseOf(Dyn dyn, Object exception) {
        return RESPONSE_EXCEPTION_8.is(exception) || RESPONSE_EXCEPTION_9.is(exception)
            ? dyn.get(exception, "response") : null;
    }

    /** @return the HTTP status an exception of the clients carries */
    static Integer statusOf(Dyn dyn, Object exception) {
        if (ES_EXCEPTION.is(exception)) {
            return number(dyn.call(exception, "status"));
        }
        if (TRANSPORT_EXCEPTION.is(exception)) {
            return number(dyn.get(exception, "statusCode")); // 9.x only
        }
        Object response = responseOf(dyn, exception);
        if (response == null) {
            return null;
        }
        EsCall call = new EsCall();
        call.response(dyn, response);
        return call.status;
    }

    /** @return {@code error.type}: a status of 400 or more, else the class of the exception, else null */
    static String errorType(Integer status, Object exception) {
        if (status != null && status >= 400) {
            return status.toString();
        }
        return exception != null ? exception.getClass().getName() : null;
    }

    /**
     * @return true for the exceptions of both clients, whose messages hold paths with document ids, response bodies
     *         and search text
     */
    static boolean isClientException(Throwable t) {
        String name = t.getClass().getName();
        return name.startsWith("co.elastic.clients.") || name.startsWith("org.elasticsearch.client.");
    }

    private static String text(Object v) {
        return v instanceof String ? (String) v : null;
    }

    private static Integer number(Object v) {
        return v instanceof Number ? ((Number) v).intValue() : null;
    }
}
