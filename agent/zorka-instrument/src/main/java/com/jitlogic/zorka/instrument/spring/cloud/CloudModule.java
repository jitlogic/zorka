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
package com.jitlogic.zorka.instrument.spring.cloud;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.http.HttpModule;

/**
 * Spring Cloud (Module {@code spring/cloud}, Probe Group {@code cloud}), one Probe class per library: every call of an
 * OpenFeign client is an {@code http} client Span that names the Feign interface method ({@link FeignProbes}), the
 * server Span of a request through Spring Cloud Gateway names the route, which has a call metric
 * ({@link GatewayProbes}), and the Spans of messages that go through a Spring Cloud Stream binder name the binding
 * ({@link StreamProbes}, only with the tracer on).
 */
public class CloudModule extends AgentModule {

    public CloudModule(ModuleContext ctx) {
        super(ctx);
        HttpModule http = ctx.require(HttpModule.class);
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group("cloud");
        new FeignProbes(ctx, http).register(group);
        new GatewayProbes(ctx, http).register(group);
        if (tm.traceEnabled()) {
            // the producer attribute belongs on the Span that Spring Integration's Module begins for the handler; only
            // the switch of its group is checked, not that the Module exists (docs/install/probes/cloud.md, Limits)
            new StreamProbes(ctx).register(group, ctx.group("integration").enabled());
        }
    }
}
