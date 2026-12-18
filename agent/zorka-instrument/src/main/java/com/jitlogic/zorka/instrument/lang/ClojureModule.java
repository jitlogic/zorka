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
package com.jitlogic.zorka.instrument.lang;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.agent.ZabbixModule;

/** Clojure language support (was {@code lang/clojure.bsh}): tracer exclusions and the metadata tag {@code CLOJURE}. */
public class ClojureModule extends AgentModule {

    public ClojureModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        if (tm.traceEnabled()) {
            ctx.tracer().exclude("clojure.**", "hiccup.**");
        }
        ZabbixModule.tagMetadata(ctx, "CLOJURE");
    }
}
