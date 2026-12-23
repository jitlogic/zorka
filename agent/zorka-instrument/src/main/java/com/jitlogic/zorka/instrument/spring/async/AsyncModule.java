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
package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;

/**
 * Spring {@code @Async} and Spring's executors (Module {@code spring/async}, Probe Group {@code async}): every
 * {@code @Async} call made inside a Span continues as an {@code async} child Span on the thread that runs it
 * ({@link AsyncProbes}); every thread pool has gauges and every rejected task is counted ({@link ExecutorProbes}).
 */
public class AsyncModule extends AgentModule {

    final AsyncProbes probes;

    public AsyncModule(ModuleContext ctx) {
        super(ctx);
        probes = new AsyncProbes(ctx);
        ProbeGroup group = ctx.group("async");
        probes.register(group);
        new ExecutorProbes(ctx, group).register();
    }
}
