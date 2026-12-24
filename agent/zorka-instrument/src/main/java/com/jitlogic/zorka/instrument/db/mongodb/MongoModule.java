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
package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;

/**
 * MongoDB (Module {@code db/mongodb}, Probe Group {@code mongodb}): a {@code db} Span per command of the sync and the
 * reactive driver, pool gauges, and a Span per change-stream event of Spring Data MongoDB ({@link MongoProbes}).
 *
 * <p>The message of an error of the server is its answer, which may quote values of documents ({@code dup key: …}), so
 * the tracer leaves out the messages of these exceptions, also with the group switched off.</p>
 */
public class MongoModule extends AgentModule {

    private static final TypeCheck SERVER_ERROR = TypeCheck.of("com.mongodb.MongoServerException");

    public MongoModule(ModuleContext ctx) {
        super(ctx);
        ctx.require(TracerModule.class).hideMessagesIf(SERVER_ERROR::is);
        new MongoProbes(ctx, ctx.group("mongodb")).register();
    }
}
