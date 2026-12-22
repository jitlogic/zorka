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

/**
 * State gauges of live library objects (pools, executors, servers, caches): the objects are tracked by weak
 * reference, and on every collection cycle the agent reads the declared getters of each object and exports them as
 * gauges, one series per object, labelled with the object's instance name.
 *
 * <p>Tracking ({@link #track}, {@link Spy#trackState}) only enqueues the object: no getter is read and nothing
 * blocks on the application thread. The collector thread drains the queue, names the object (its instance value's
 * {@code toString()}; null or empty gives {@code <SimpleClassName>@<identityHashCode hex>}; a name taken by another
 * live object gets {@code #2}, {@code #3}, …) and reads the getters through {@link Dyn#get}. A {@code Number} sets
 * the series, a {@code Boolean} sets 1 or 0, anything else (null, a miss, a getter that throws) removes the series
 * for that cycle. When the object is garbage collected its series are removed.</p>
 *
 * <p>Getters run on the collector thread: choose cheap reads that take no heavy locks. A set tracks at most
 * {@code metrics.series.max} live objects; further ones are not tracked and counted in {@code StateDropped}.</p>
 *
 * <p>The gauge set of a disabled Probe Group is inert: nothing is declared, tracked or exported. Never throws.</p>
 *
 * @since 1.1
 */
public interface GaugeSet {

    /**
     * Declares a gauge of this set: a metric {@code otelName} labelled with the set's instance label, then the names
     * of {@code constLabels}. Several gauges may share an {@code otelName} with different const label values.
     * Its Zabbix key is {@code <zabbixFamily>.<stat>[<instance>,<const label values…>]}, {@code stat} being the last
     * segment of {@code otelName}. A configuration error (a missing argument, a path element ending in {@code ()},
     * malformed const labels, a key already used in this set) is logged and the gauge is not added.
     *
     * @param otelName    OpenTelemetry metric name, e.g. {@code db.client.connection.count}
     * @param unit        UCUM unit, e.g. {@code {connection}}
     * @param constLabels comma-separated {@code name=value} pairs, e.g. {@code state=idle}, or null for none
     * @param getterPath  path of fields and getters, as {@link Dyn#get} follows it ({@code x}: {@code getX()},
     *                    {@code isX()}, a public no-argument method {@code x()}, then the field); an element ending in
     *                    {@code ()} is refused, and no element may name a method that changes state
     * @return this set
     */
    GaugeSet gauge(String otelName, String unit, String constLabels, String... getterPath);

    /**
     * As {@link #gauge}, for a getter that answers −1 when its library does not have the value: a reading of exactly −1
     * removes the object's series of this gauge for that cycle, so it is neither exported nor answered by its Zabbix
     * key. Every other number, other negative ones included, is exported.
     *
     * @return this set
     * @since 1.1
     */
    GaugeSet optionalGauge(String otelName, String unit, String constLabels, String... getterPath);

    /**
     * Tracks an object (glue code; Probes use {@link Spy#trackState}). An object already tracked is ignored, a null
     * one too.
     *
     * @param obj      the object, held by weak reference
     * @param instance its instance name, or null for a generated one
     */
    void track(Object obj, String instance);
}
