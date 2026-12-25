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
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.db.DbParams;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.util.Map;

import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.METHOD;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.REQ;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.THIS;

/**
 * Query parameters between the building of a query request, the one place that sees them, and its sending. Used only
 * with {@code sql.params=yes}. Requests are held weakly: one never sent takes its parameters with it.
 */
final class CouchbaseParams {

    /** Second argument: the {@code CoreQueryOptions} of {@code queryRequest}. */
    static final String OPTIONS = "OPTIONS";

    /** Most requests built and not yet sent that keep their parameters. */
    private static final int MAX_REQUESTS = 10000;

    private final Dyn dyn;
    private final Tracer tracer;
    private final WeakIdentityMap<DbParams.Values> held = new WeakIdentityMap<DbParams.Values>(MAX_REQUESTS);

    CouchbaseParams(Dyn dyn, Tracer tracer) {
        this.dyn = dyn;
        this.tracer = tracer;
    }

    /** @return number of requests whose parameters are held */
    int size() {
        return held.size();
    }

    /**
     * {@code CB_QUERY_PARAMS}: keeps the parameters of the returned request {@link CouchbaseRequests#REQ}: those of
     * the options, or for {@code toExecuteRequest} those of the prepared request, which can be executed again.
     */
    Map<String, Object> built(Map<String, Object> rec) {
        try {
            held.put(rec.get(REQ), "toExecuteRequest".equals(rec.get(METHOD))
                ? held.get(rec.get(THIS)) : values(rec.get(OPTIONS)));
        } catch (Throwable e) {
            // never into the application
        }
        return rec;
    }

    /** @return the parameters of query options, or null when there are none */
    private DbParams.Values values(Object options) {
        DbParams.Values ret = new DbParams.Values();
        Object named = dyn.call(options, "namedParameters");
        if (named != null) {
            for (Object o : dyn.each(dyn.call(named, "properties"))) {
                if (ret.size() == DbParams.MAX_VALUES) {
                    break;
                }
                if (o instanceof Map.Entry) {
                    Map.Entry<?, ?> e = (Map.Entry<?, ?>) o;
                    String name = String.valueOf(e.getKey());
                    ret.set(name.startsWith("$") ? name.substring(1) : name, text(e.getValue()));
                }
            }
        }
        Object positional = dyn.call(options, "positionalParameters");
        if (positional != null) {
            int i = 0;
            for (Object value : dyn.each(positional)) {
                if (i == DbParams.MAX_VALUES) {
                    break;
                }
                ret.set(i++, text(value));
            }
        }
        return ret.size() > 0 ? ret : null;
    }

    /** @return the text of a value node, the JSON of an object or array */
    private Object text(Object node) {
        return Boolean.TRUE.equals(dyn.call(node, "isValueNode")) ? dyn.call(node, "asText") : String.valueOf(node);
    }

    /** {@code CB_SEND}: moves the parameters of {@link CouchbaseRequests#REQ} to its Async Span. */
    Map<String, Object> attributes(Map<String, Object> rec) {
        try {
            Object request = rec.get(REQ);
            DbParams.Values values = held.remove(request);
            if (values != null) {
                values.forEach((name, value) -> tracer.asyncSpanAttr(request, name, value));
            }
        } catch (Throwable e) {
            // never into the application
        }
        return rec;
    }
}
