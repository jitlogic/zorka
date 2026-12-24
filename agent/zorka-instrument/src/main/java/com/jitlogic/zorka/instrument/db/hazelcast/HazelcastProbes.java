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
package com.jitlogic.zorka.instrument.db.hazelcast;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.db.MapCalls;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * The Probes of {@code db/hazelcast} (Hazelcast client 5.1.7 to 5.7.0):
 * <ul>
 *   <li>{@code HZ_OP}: the sync operations of the two {@code IMap} client proxies.</li>
 *   <li>{@code HZ_ASYNC}: their single-key async operations ({@code deleteAsync} exists from 5.4.0). The return type
 *       keeps out the compiler bridges, which return {@code CompletionStage}.</li>
 *   <li>{@code HZ_INVOKE}: {@code ClientInvocation.invoke()} and {@code invokeUrgent()}: inside an async operation the
 *       first request for its map begins the Async Span, keyed by the invocation.</li>
 *   <li>{@code HZ_DONE}: {@code ClientInvocation.complete(Object)} and {@code completeExceptionally(Throwable)}: ends
 *       it.</li>
 * </ul>
 */
final class HazelcastProbes {

    private static final String MAP_PROXY = "com.hazelcast.client.impl.proxy.ClientMapProxy";
    private static final String NEAR_PROXY = "com.hazelcast.client.map.impl.nearcache.NearCachedClientMapProxy";

    private static final String SYNC = "~(get|getAll|put|putAll|set|remove|delete|containsKey|putIfAbsent|replace"
        + "|tryPut|putTransient|evict|evictAll|clear|size|keySet|values|entrySet|executeOnKey|executeOnKeys"
        + "|executeOnEntries)";
    private static final Set<String> ASYNC = new HashSet<String>(Arrays.asList(
        "getAsync", "putAsync", "setAsync", "removeAsync", "deleteAsync", "submitToKey"));
    private static final String ASYNC_RETURN = "com.hazelcast.spi.impl.InternalCompletableFuture";
    private static final String INVOCATION = "com.hazelcast.client.impl.spi.impl.ClientInvocation";

    private static final String THIS = "THIS";

    private HazelcastProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, MapCalls calls) {
        Spy spy = ctx.spy();
        group.add(calls.sync("HZ_OP")
            .include(spy.byMethod(MAP_PROXY, SYNC), spy.byMethod(NEAR_PROXY, SYNC)));
        String async = "~(" + String.join("|", new TreeSet<String>(ASYNC)) + ")";
        group.add(calls.async("HZ_ASYNC", ASYNC)
            .include(spy.byMethod(Spy.AC_PUBLIC, MAP_PROXY, async, ASYNC_RETURN),
                spy.byMethod(Spy.AC_PUBLIC, NEAR_PROXY, async, ASYNC_RETURN)));

        final Dyn dyn = ctx.dyn();
        group.add(spy.instrument("HZ_INVOKE")
            .include(spy.byMethod(INVOCATION, "~(invoke|invokeUrgent)"))
            .onEnter(spy.fetchArg(THIS, 0), calls.begin((rec, map) -> {
                Object invocation = rec.get(THIS);
                // a client's first async call may send requests of its own (partitions, schemas)
                return map == null || map.equals(dyn.field(invocation, "objectName")) ? invocation : null;
            })));
        group.add(calls.completion("HZ_DONE")
            .include(spy.byMethod(0, INVOCATION, "complete", "void", "java.lang.Object", Spy.SM_NOARGS),
                spy.byMethod(0, INVOCATION, "completeExceptionally", "void", "java.lang.Throwable",
                    Spy.SM_NOARGS)));
    }
}
