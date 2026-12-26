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
package com.jitlogic.zorka.agent.early;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * A Probe on {@code Properties.list}: the JVM loads {@code Properties} before any agent, and the agent never calls
 * {@code list}.
 */
public class EarlyProbeModule extends AgentModule {

    public EarlyProbeModule(ModuleContext ctx) {
        super(ctx);
        Spy spy = ctx.spy();
        SpyProcessor report = rec -> {
            ctx.log().info("EARLY-PROBE-CALLED");
            return rec;
        };
        spy.add(spy.instrument("EARLY_PROBE")
                .include(spy.byMethod("java.util.Properties", "list"))
                .onEnter(report));
    }
}
