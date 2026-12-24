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
package com.jitlogic.zorka.instrument.spring.integration;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * Spring Integration (Module {@code spring/integration}, Probe Group {@code integration}), one Probe class per kind of
 * hook: message handlers ({@link HandlerProbes}), message-driven inbound adapters and gateways
 * ({@link InboundProbes}), gateway interfaces ({@link GatewayProbes}) and pollers ({@link PollerProbes}). Each Probe
 * hooks the one abstract class that declares the method for all adapters. With {@code tracer = no} only the metrics are
 * taken.
 */
public class IntegrationModule extends AgentModule {

    public IntegrationModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        TracerModule tm = ctx.require(TracerModule.class);
        ProbeGroup group = ctx.group("integration");
        SiObjects objects = new SiObjects(ctx, group.metrics(), tm);
        new HandlerProbes(spy, objects).register(group);
        new InboundProbes(ctx, objects).register(group);
        new GatewayProbes(ctx, objects).register(group);
        new PollerProbes(ctx, objects).register(group);
    }
}
