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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * Redis clients (Module {@code db/redis}, Probe Group {@code redis}): a {@code db} Span per command of Lettuce
 * ({@link LettuceProbes}) and of Jedis ({@link JedisProbes}), one per pipeline of Spring Data Redis
 * ({@link SpringDataRedisProbes}) and one per message of its listeners ({@link RedisListenerProbes}). Keys, values,
 * arguments, replies, channels and messages are never read.
 *
 * <p>An error reply repeats arguments of the command in its message, so the tracer leaves out the messages of the
 * clients' error reply exceptions ({@link RedisCalls#isErrorReply}), and those of a listener adapter's exception,
 * which can hold the payload ({@link RedisListenerProbes#isListenerWrapper}), also with the group switched off.</p>
 */
public class RedisModule extends AgentModule {

    /** Name of the Probe Group. */
    public static final String GROUP = "redis";

    public RedisModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        tm.hideMessagesIf(RedisCalls::isErrorReply);
        tm.hideMessagesIf(RedisListenerProbes::isListenerWrapper);
        ProbeGroup group = ctx.group(GROUP);
        RedisCalls calls = new RedisCalls(ctx, tm, group.metrics());
        if (tm.traceEnabled()) {
            new LettuceProbes(ctx, tm, calls).register(group);
            new RedisListenerProbes(ctx, tm).register(group);
        } else {
            ctx.log().info("Lettuce and listener Probes need the tracer (tracer = yes): none registered.");
        }
        new JedisProbes(ctx, calls).register(group);
        new SpringDataRedisProbes(ctx, tm, calls).register(group);
    }
}
