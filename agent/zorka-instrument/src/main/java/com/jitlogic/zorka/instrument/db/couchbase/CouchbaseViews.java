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

/**
 * Views of core-io objects for {@code Dyn.as}, with only the members the Probes may read: never the key, the content
 * or a {@code toString()}, which hold the document id. Public, and only JDK types and other views: generated glue
 * cannot implement a non-public interface from another runtime package.
 */
public final class CouchbaseViews {

    private CouchbaseViews() {
    }

    /** {@code core.msg.Request}. */
    public interface Request {
        String name();

        RequestContext context();
    }

    /** {@code core.msg.RequestContext}. */
    public interface RequestContext {
        /** @return the node of the last dispatch, or null before the first */
        HostAndPort lastDispatchedTo();
    }

    /** {@code core.util.HostAndPort}. */
    public interface HostAndPort {
        String host();

        int port();
    }

    /** {@code core.msg.kv.KeyValueRequest}. */
    public interface KeyValueRequest {
        CollectionIdentifier collectionIdentifier();
    }

    /** {@code core.io.CollectionIdentifier}. */
    public interface CollectionIdentifier {
        String bucket();

        /** @return an {@code Optional} of a String */
        Object scope();

        /** @return an {@code Optional} of a String */
        Object collection();
    }

    /** {@code core.msg.query.QueryRequest}. */
    public interface QueryRequest {
        String statement();

        /** @return the bucket, or null for a query of the cluster */
        String bucket();

        String scope();
    }

    /** {@code core.msg.Response}. */
    public interface Response {
        /** @return a constant of the enum {@code core.msg.ResponseStatus} */
        Object status();
    }

    /** {@code core.msg.CancellationReason}. */
    public interface CancellationReason {
        String identifier();
    }
}
