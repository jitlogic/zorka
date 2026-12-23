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
package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;
import com.jitlogic.zorka.instrument.db.DbSystems;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseViews.CancellationReason;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseViews.CollectionIdentifier;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseViews.HostAndPort;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseViews.KeyValueRequest;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseViews.QueryRequest;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseViews.Request;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseViews.RequestContext;
import com.jitlogic.zorka.instrument.db.couchbase.CouchbaseViews.Response;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads core requests into record fields. Both processors stop the chain (return null) for a request that is not a
 * user operation: the SDK sends its config polling, collection lookups and pings through the same methods.
 */
final class CouchbaseRequests {

    /** The object a hooked method was called on, where it is not {@link #REQ}. */
    static final String THIS = "THIS";
    /** The request: key of its Async Span. */
    static final String REQ = "REQ";
    /** Argument of the terminal method: response, error or cancellation reason. */
    static final String ARG = "ARG";
    /** Name of the terminal method. */
    static final String METHOD = "METHOD";
    /** Error of {@code asyncEnd}: a {@code Throwable}, true for a cancellation, absent for an answer. */
    static final String ERR = "ERR";
    static final String STATUS = "STATUS";
    static final String PORT = "PORT";
    static final String STATEMENT = "STATEMENT";

    /** {@code name()} of a SQL++ query request. */
    private static final String QUERY = "query";

    /** {@code name()} of the key-value requests of user operations. */
    private static final Set<String> KEY_VALUE = new HashSet<String>(Arrays.asList(
        "get", "get_or_null", "get_and_lock", "get_and_touch", "exists", "get_replica", "lookup_in",
        "lookup_in_replica", "mutate_in", "insert", "upsert", "replace", "remove", "touch", "unlock", "append",
        "prepend", "increment", "decrement"));

    private final Dyn dyn;

    CouchbaseRequests(Dyn dyn) {
        this.dyn = dyn;
    }

    /** {@code CB_SEND}: system, operation, namespace, collection and statement of {@link #REQ}. */
    Map<String, Object> sent(Map<String, Object> rec) {
        try {
            Object req = rec.get(REQ);
            Request request = dyn.as(Request.class, req);
            String name = request != null ? request.name() : null;
            if (!isUserOperation(name)) {
                return null;
            }
            rec.put(DbMetrics.SYSTEM, DbSystems.COUCHBASE);
            if (QUERY.equals(name)) {
                query(rec, dyn.as(QueryRequest.class, req));
            } else {
                rec.put(DbMetrics.OPERATION, name);
                keyValue(rec, dyn.as(KeyValueRequest.class, req).collectionIdentifier());
            }
            return rec;
        } catch (Throwable e) {
            return null; // never into the application
        }
    }

    private static boolean isUserOperation(String name) {
        return KEY_VALUE.contains(name) || QUERY.equals(name);
    }

    private static void query(Map<String, Object> rec, QueryRequest q) {
        String statement = q.statement();
        rec.put(STATEMENT, statement);
        rec.put(DbMetrics.OPERATION, DbOperations.of(statement));
        rec.put(DbMetrics.NAMESPACE, namespace(q.bucket(), q.scope()));
    }

    private static void keyValue(Map<String, Object> rec, CollectionIdentifier c) {
        if (c != null) {
            rec.put(DbMetrics.NAMESPACE, namespace(c.bucket(), text(c.scope())));
            rec.put(DbMetrics.COLLECTION, text(c.collection()));
        }
    }

    private static String namespace(String bucket, String scope) {
        return bucket == null || scope == null ? bucket : bucket + "|" + scope;
    }

    private static String text(Object optional) {
        Object v = optional instanceof Optional ? ((Optional<?>) optional).orElse(null) : null;
        return v instanceof String ? (String) v : null;
    }

    /** {@code CB_DONE}: server of {@link #REQ}, and status or error of {@link #ARG} by {@link #METHOD}. */
    Map<String, Object> done(Map<String, Object> rec) {
        try {
            Request request = dyn.as(Request.class, rec.get(REQ));
            if (request == null || !isUserOperation(request.name())) {
                return null;
            }
            server(rec, request.context());
            outcome(rec, rec.get(METHOD), rec.get(ARG));
            return rec;
        } catch (Throwable e) {
            return rec; // never into the application; the Span still ends
        }
    }

    private static void server(Map<String, Object> rec, RequestContext context) {
        HostAndPort node = context != null ? context.lastDispatchedTo() : null;
        if (node != null && node.host() != null) {
            rec.put(DbMetrics.SERVER, node.host());
            rec.put(PORT, node.port());
        }
    }

    private void outcome(Map<String, Object> rec, Object method, Object arg) {
        if ("succeed".equals(method)) {
            Response response = dyn.as(Response.class, arg);
            Object status = response != null ? response.status() : null;
            String name = status instanceof Enum ? ((Enum<?>) status).name() : null;
            if (!"SUCCESS".equals(name)) {
                rec.put(STATUS, name);
            }
        } else if ("fail".equals(method)) {
            rec.put(ERR, arg instanceof Throwable ? arg : Boolean.TRUE);
            if (arg instanceof Throwable) {
                rec.put(Spy.ERROR_TYPE, arg.getClass().getName());
            }
        } else {
            rec.put(ERR, Boolean.TRUE);
            CancellationReason reason = dyn.as(CancellationReason.class, arg);
            boolean timeout = reason != null && "TIMEOUT".equals(reason.identifier());
            rec.put(Spy.ERROR_TYPE, timeout ? "timeout" : "cancelled");
        }
    }
}
