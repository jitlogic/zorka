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

package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Tomcat monitoring (Module {@code apache/tomcat}): requires {@link CatalinaModule} for request tracing, registers
 * the platform MBean server, and exports the thread pool and connection gauges of each connector's endpoint, read
 * from the live object (no MBean registry needed): gauge sets {@code tomcat.threads} and {@code tomcat.connections}
 * (instance label {@code tomcat.connector.name}) in the Probe Group {@code http.server}. Probe
 * {@code TOMCAT_ENDPOINT} tracks the endpoint at the return of {@code AbstractEndpoint.start()}, where its executor
 * exists. The limit of threads is read from the executor, not {@code getMaxThreads()}, which is -1 for an external
 * (virtual-thread) executor; such an executor has no thread series, its connection series stay. The connection count is
 * optional: Tomcat answers -1 when it does not count ({@code maxConnections} -1, or a stopped connector).
 */
public class TomcatModule extends AgentModule {

    private static final String FAMILY_THREADS = "tomcat.threads";
    private static final String FAMILY_CONNECTIONS = "tomcat.connections";
    private static final String INSTANCE = "tomcat.connector.name";

    public TomcatModule(ModuleContext ctx) {
        super(ctx);
        JvmModule jvm = ctx.require(JvmModule.class);
        ctx.require(CatalinaModule.class);
        HttpModule http = ctx.require(HttpModule.class);

        gauges(http);
        ZabbixModule.tagMetadata(ctx, "TOMCAT");

        jvm.autoregister();
    }

    private void gauges(HttpModule http) {
        Spy spy = ctx.spy();
        GaugeSet threads = http.serverGroup().metrics().gaugeSet(FAMILY_THREADS, INSTANCE)
            .gauge("tomcat.thread.count", "{thread}", null, "executor", "poolSize")
            .gauge("tomcat.thread.busy", "{thread}", null, "executor", "activeCount")
            .gauge("tomcat.thread.limit", "{thread}", null, "executor", "maximumPoolSize")
            .gauge("tomcat.thread.queued", "{task}", null, "executor", "queue", "size");
        GaugeSet connections = http.serverGroup().metrics().gaugeSet(FAMILY_CONNECTIONS, INSTANCE)
            .optionalGauge("tomcat.connection.count", "{connection}", null, "connectionCount")
            .gauge("tomcat.connection.limit", "{connection}", null, "maxConnections");
        http.serverGroup().add(spy.instrument("TOMCAT_ENDPOINT")
            .onReturn(spy.fetchArg("THIS", 0), spy.get("NAME", "THIS", "name"),
                spy.trackState(threads, "THIS", "NAME"), spy.trackState(connections, "THIS", "NAME"))
            .include(spy.byMethod(0, "org.apache.tomcat.util.net.AbstractEndpoint", "start", "void")));
    }
}
