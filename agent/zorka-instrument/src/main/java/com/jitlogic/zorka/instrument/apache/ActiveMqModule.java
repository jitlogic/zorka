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
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.instrument.agent.JvmModule;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.servers.JettyModule;

/**
 * Apache ActiveMQ (was {@code apache/activemq.bsh}): the {@code activemq.health} Zabbix Key, and the platform MBean
 * server registered as {@code java}. ActiveMQ embeds Jetty, so it requires {@code servers/jetty}.
 */
public class ActiveMqModule extends AgentModule {

    private static final String MBS = "java";

    public ActiveMqModule(ModuleContext ctx) {
        super(ctx);
        JvmModule jvm = ctx.require(JvmModule.class);
        ctx.require(TracerModule.class);
        ctx.require(JettyModule.class);

        jvm.autoregister();
    }

    /** @return 1 if the health of the broker is {@code Good}, 2 otherwise (also when the broker is not found) */
    @ZabbixKey("activemq.health")
    public int health(String brokerName) {
        Object status = ctx.jmx().get(MBS, "org.apache.activemq:type=Broker,brokerName=" + brokerName
            + ",service=Health", "CurrentStatus");
        return "Good".equals(status) ? 1 : 2;
    }
}
