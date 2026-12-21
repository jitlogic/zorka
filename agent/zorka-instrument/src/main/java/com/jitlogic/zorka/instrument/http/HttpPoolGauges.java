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

package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * The one declaration of the HTTP client pool gauges: gauge set {@code http.client.pool} (instance label
 * {@link HttpModule#POOL_NAME}) with {@link HttpModule#OPEN_CONNECTIONS} ({@code http.connection.state=active|idle}),
 * {@link #MAX}, {@link #PENDING} and {@link #COUNT}. Every client Module with a connection pool declares its pools through here, so the
 * declarations are identical and the metrics API shares one metric per name. Each method adds one gauge read by the
 * library's getter path; a gauge never added does not exist for that library. Call {@link #trackState} after them.
 */
public final class HttpPoolGauges {

    /** Zabbix family of the gauge set. */
    public static final String FAMILY = "http.client.pool";
    /** Name of the gauge of the most connections a pool holds. */
    public static final String MAX = "http.client.connection.max";
    /** Name of the gauge of the requests waiting for a connection. */
    public static final String PENDING = "http.client.connection.pending_requests";
    /** Name of the gauge of the connections a pool holds (for a pool that cannot tell active from idle). */
    public static final String COUNT = "http.client.connection.count";

    private final GaugeSet set;

    /** @param metrics metrics of the Probe Group {@code http.client}: the set of a disabled group is inert */
    public HttpPoolGauges(Metrics metrics) {
        this.set = metrics.gaugeSet(FAMILY, HttpModule.POOL_NAME);
    }

    /** {@code http.client.open_connections} with {@code http.connection.state=active} (connections leased). */
    public HttpPoolGauges active(String... path) {
        set.gauge(HttpModule.OPEN_CONNECTIONS, "{connection}", HttpModule.CONNECTION_STATE + "=active", path);
        return this;
    }

    /** {@code http.client.open_connections} with {@code http.connection.state=idle} (connections available). */
    public HttpPoolGauges idle(String... path) {
        set.gauge(HttpModule.OPEN_CONNECTIONS, "{connection}", HttpModule.CONNECTION_STATE + "=idle", path);
        return this;
    }

    /** {@code http.client.connection.max}. */
    public HttpPoolGauges max(String... path) {
        set.gauge(MAX, "{connection}", null, path);
        return this;
    }

    /** {@code http.client.connection.pending_requests}. */
    public HttpPoolGauges pending(String... path) {
        set.gauge(PENDING, "{request}", null, path);
        return this;
    }

    /** {@code http.client.connection.count}: every connection of the pool, active and idle. */
    public HttpPoolGauges count(String... path) {
        set.gauge(COUNT, "{connection}", null, path);
        return this;
    }

    /**
     * Tracks the pool of a record field, named by another field (null: {@code <SimpleClassName>@<hash>}). Only
     * enqueues the object; never throws into the application.
     */
    public SpyProcessor trackState(Spy spy, String objField, String nameField) {
        final SpyProcessor track = spy.trackState(set, objField, nameField);
        return rec -> {
            try {
                track.process(rec);
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }
}
