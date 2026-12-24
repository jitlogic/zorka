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

package com.jitlogic.zorka.api;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The Trace Types: the category of a Span, as given to {@link Tracer#begin} and shown by zico as icon and
 * description. A Trace Type names what kind of work the Span is; the technology (Tomcat, PostgreSQL, Kafka) is an
 * attribute of the Span, such as {@code db.system.name} or {@code messaging.system}. Modules use these constants
 * instead of string literals.
 */
public final class TraceTypes {

    /** An incoming or outgoing HTTP exchange; technology attribute {@code span.kind}. */
    public static final String HTTP = "http";

    /** A database call; technology attribute {@code db.system.name}. */
    public static final String DB = "db";

    /** Sending or receiving a message; technology attribute {@code messaging.system}. */
    public static final String MESSAGING = "messaging";

    /** A remote procedure call (RMI, gRPC, EJB, ...); technology attribute {@code rpc.system}. */
    public static final String RPC = "rpc";

    /** A GraphQL operation. */
    public static final String GRAPHQL = "graphql";

    /** A WebSocket exchange. */
    public static final String WEBSOCKET = "websocket";

    /** A scheduled or batch job; technology attribute {@code job.system}. */
    public static final String JOB = "job";

    /** Work that finishes on another thread (an Async Span). */
    public static final String ASYNC = "async";

    /** An integration endpoint or route (Spring Integration, Camel). */
    public static final String INTEGRATION = "integration";

    /** A mail operation. */
    public static final String MAIL = "mail";

    /** Application startup. */
    public static final String STARTUP = "startup";

    /** Framework-internal work of Spring. */
    public static final String SPRING = "spring";

    /** A circuit breaker, retry or concurrency limit; technology attribute {@code breaker.system}. */
    public static final String BREAKER = "breaker";

    /**
     * Business code of the application, the default Trace Type of {@code @Trace}; described by the attribute
     * {@code app.operation}.
     *
     * @since 1.2
     */
    public static final String APP = "app";

    /** All Trace Types, unmodifiable, in the order of the constants above. */
    public static final List<String> ALL = Collections.unmodifiableList(Arrays.asList(
        HTTP, DB, MESSAGING, RPC, GRAPHQL, WEBSOCKET, JOB, ASYNC, INTEGRATION, MAIL, STARTUP, SPRING, BREAKER, APP));

    private TraceTypes() {
    }
}
