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
package com.jitlogic.zorka.instrument.db.infinispan;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbSystems;
import com.jitlogic.zorka.instrument.db.MapCalls;

import java.net.SocketTimeoutException;

/**
 * Infinispan Hot Rod client (Module {@code db/infinispan}, Probe Group {@code infinispan}): a {@code db} Span per
 * operation of a {@code RemoteCache} ({@link InfinispanProbes}). Embedded caches are not hooked. With
 * {@code tracer = no} no Probe is registered.
 *
 * <p>The client prints key and value into its messages, so the tracer leaves out the messages of its exceptions
 * ({@link #printsKeyAndValue}), also with the group switched off.</p>
 */
public class InfinispanModule extends AgentModule {

    /** Name of the Probe Group and of the re-entry guard. */
    public static final String GROUP = "infinispan";

    private static final String CLIENT = "org.infinispan.client.hotrod.";

    public InfinispanModule(ModuleContext ctx) {
        super(ctx);
        TracerModule tm = ctx.require(TracerModule.class);
        tm.hideMessagesIf(InfinispanModule::printsKeyAndValue);
        ProbeGroup group = ctx.group(GROUP);
        if (!tm.traceEnabled()) {
            ctx.log().info("Infinispan Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        InfinispanProbes.register(ctx, group, new MapCalls(ctx, tm, group, DbSystems.INFINISPAN));
    }

    /**
     * True for an exception of the client, and for a {@code SocketTimeoutException} made in the client: up to 15.0
     * its message starts with the operation, {@code key=} and {@code value=} included. The stack is read only for
     * that class. Never throws.
     */
    static boolean printsKeyAndValue(Throwable t) {
        if (t.getClass().getName().startsWith(CLIENT)) {
            return true;
        }
        if (t.getClass() != SocketTimeoutException.class) {
            return false;
        }
        StackTraceElement[] stack = t.getStackTrace();
        return stack.length > 0 && stack[0].getClassName().startsWith(CLIENT);
    }
}
