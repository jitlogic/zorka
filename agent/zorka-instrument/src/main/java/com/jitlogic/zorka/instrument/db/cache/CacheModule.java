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
package com.jitlogic.zorka.instrument.db.cache;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;

/**
 * Spring's cache abstraction (Module {@code db/cache}, Probe Group {@code cache}): every
 * {@code org.springframework.cache.Cache} implementation has request counters by result and write counters by
 * operation, and the cache name and result are attributes of the current Span ({@link CacheProbes}). Cache keys and
 * values are never read.
 */
public class CacheModule extends AgentModule {

    final CacheProbes probes;

    public CacheModule(ModuleContext ctx) {
        super(ctx);
        probes = new CacheProbes(ctx, ctx.group("cache"));
        probes.register();
    }
}
