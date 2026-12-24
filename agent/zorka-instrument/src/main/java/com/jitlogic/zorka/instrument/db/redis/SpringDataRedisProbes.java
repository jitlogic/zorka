/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;

/**
 * Probe of Spring Data Redis 3.0 to 4.2, over either client. {@code DATA_REDIS_PIPELINE}: the
 * {@code executePipelined} methods of {@code RedisTemplate}, one {@code BATCH} Span around the outermost one (guard
 * {@value RedisCalls#PIPELINE_GUARD}), so the {@code sync} of a Jedis pipeline inside it adds none; the command Spans
 * of Lettuce inside it are its children. Its width is the number of replies the method returns. The template knows no
 * server.
 */
final class SpringDataRedisProbes {

    private static final String TEMPLATE = "org.springframework.data.redis.core.RedisTemplate";

    private static final String RESULT = "RESULT";

    private final Spy spy;
    private final Tracer tracer;
    private final RedisCalls calls;
    private final boolean traced;

    SpringDataRedisProbes(ModuleContext ctx, TracerModule tm, RedisCalls calls) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.calls = calls;
        this.traced = tm.traceEnabled();
    }

    void register(ProbeGroup group) {
        group.add(calls.sync("DATA_REDIS_PIPELINE", RedisCalls.PIPELINE_GUARD,
                spy.put(DbMetrics.OPERATION, DbOperations.BATCH))
            .include(spy.byMethod(Spy.AC_PUBLIC, TEMPLATE, "executePipelined", null))
            .onReturn(spy.fetchRetVal(RESULT), width()));
    }

    private SpyProcessor width() {
        return rec -> {
            int width = RedisCalls.size(rec.get(RESULT));
            if (traced && width >= 2) {
                tracer.newAttr(RedisCalls.BATCH_SIZE, width);
            }
            return rec;
        };
    }
}
