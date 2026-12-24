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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.db.MapCalls;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The Probes of {@code db/infinispan} (Hot Rod client 14.0 to 16.3):
 * <ul>
 *   <li>{@code ISPN_OP}: the sync operations, which all are methods of {@code RemoteCacheSupport}.</li>
 *   <li>{@code ISPN_ASYNC}: the async operations of the four cache classes. The single-key ones with one request are
 *       traced; the compute and merge ones, and the lambdas of {@code RemoteCacheImpl} that send the second request of
 *       a conditional or compute operation on the thread of the response, only hold the group's guard, so that the
 *       second request is no operation of its own.</li>
 *   <li>{@code ISPN_BEGIN_14}, {@code ISPN_DONE_14} (14.0 to 15.0): the operation is the future of its result. Its
 *       constructor, on the calling thread, begins the Async Span; {@code complete} and
 *       {@code completeExceptionally} end it.</li>
 *   <li>{@code ISPN_BEGIN_15} (15.2 and later): {@code OperationDispatcher.execute(HotRodOperation)}, or
 *       {@code executeOnSingleAddress} for a send without it: begins the Async Span, keyed by the operation's
 *       future.</li>
 *   <li>{@code ISPN_DONE_15}: {@code OperationDispatcher.handleResponse}, which every response, failure and client
 *       timeout goes through. A success ends the Span on entry, before the future runs the application's
 *       continuations; a failure ends it on return when the future is done, else the operation was sent again.</li>
 * </ul>
 * Never read: the operations' {@code toString()} and messages, which print key and value.
 */
final class InfinispanProbes {

    private static final String CACHE_SUPPORT = "org.infinispan.client.hotrod.impl.RemoteCacheSupport";

    private static final String SYNC = "~(get|getAll|put|putAll|putIfAbsent|replace|remove|containsKey|size|clear"
        + "|getWithMetadata|replaceWithVersion|removeWithVersion|compute|computeIfAbsent|computeIfPresent|merge)";
    private static final String CACHE_IMPL = "org.infinispan.client.hotrod.impl.RemoteCacheImpl";
    private static final String[] CACHES = {CACHE_SUPPORT, CACHE_IMPL,
        "org.infinispan.client.hotrod.impl.DelegatingRemoteCache",
        "org.infinispan.client.hotrod.impl.InvalidatedNearRemoteCache"};
    private static final Set<String> TRACED = new LinkedHashSet<String>(Arrays.asList("getAsync", "putAsync",
        "putIfAbsentAsync", "replaceAsync", "removeAsync", "containsKeyAsync", "getWithMetadataAsync",
        "removeWithVersionAsync", "replaceWithVersionAsync"));
    /** Hooked with the traced ones, to hold the guard only: they send several requests. */
    private static final List<String> UNTRACED = Arrays.asList("computeAsync", "computeIfAbsentAsync",
        "computeIfPresentAsync", "mergeAsync");
    /** The continuations of the two-step operations. */
    private static final String SECOND_STEPS = "~lambda\\$(replace|remove|compute\\w*)Async\\$.*";
    private static final String FUTURE = "java.util.concurrent.CompletableFuture";
    /** The class of an operation up to 15.0, its interface from 15.2. */
    private static final String OPERATION = "org.infinispan.client.hotrod.impl.operations.HotRodOperation";
    private static final String DISPATCHER = "org.infinispan.client.hotrod.impl.transport.netty.OperationDispatcher";
    private static final String ADDRESS = "java.net.SocketAddress";

    private static final String THIS = "THIS";
    private static final String OP = "OP";
    private static final String ERR = "ERR";

    private InfinispanProbes() {
    }

    static void register(ModuleContext ctx, ProbeGroup group, MapCalls calls) {
        Spy spy = ctx.spy();
        group.add(calls.sync("ISPN_OP").include(spy.byMethod(CACHE_SUPPORT, SYNC)));

        Set<String> hooked = new LinkedHashSet<String>(TRACED);
        hooked.addAll(UNTRACED);
        String names = "~(" + String.join("|", hooked) + ")";
        SpyMatcher[] async = new SpyMatcher[CACHES.length + 1];
        for (int i = 0; i < CACHES.length; i++) {
            async[i] = spy.byMethod(Spy.AC_PUBLIC, CACHES[i], names, FUTURE);
        }
        async[CACHES.length] = spy.byMethod(0, CACHE_IMPL, SECOND_STEPS, null);
        group.add(calls.async("ISPN_ASYNC", TRACED).include(async));

        // 14.0 to 15.0: from 15.2 HotRodOperation is an interface, so neither matches
        group.add(spy.instrument("ISPN_BEGIN_14")
            .include(spy.byMethod(0, OPERATION, "<init>", null))
            .onReturn(spy.fetchArg(THIS, 0), calls.begin((rec, cache) -> rec.get(THIS))));
        group.add(calls.completion("ISPN_DONE_14")
            .include(spy.byMethod(0, OPERATION, "complete", "boolean", "java.lang.Object", Spy.SM_NOARGS),
                spy.byMethod(0, OPERATION, "completeExceptionally", "boolean", "java.lang.Throwable",
                    Spy.SM_NOARGS)));

        final Dyn dyn = ctx.dyn();
        group.add(spy.instrument("ISPN_BEGIN_15")
            .include(spy.byMethod(Spy.AC_PUBLIC, DISPATCHER, "execute", null, OPERATION, Spy.SM_NOARGS),
                spy.byMethod(Spy.AC_PUBLIC, DISPATCHER, "executeOnSingleAddress", null, OPERATION, ADDRESS,
                    Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(OP, 1),
                calls.begin((rec, cache) -> future(dyn, rec.get(OP)))));
        group.add(spy.instrument("ISPN_DONE_15")
            .include(spy.byMethod(Spy.AC_PUBLIC, DISPATCHER, "handleResponse", "void", OPERATION, "long", ADDRESS,
                "java.lang.Object", "java.lang.Throwable", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(OP, 1), spy.fetchArg(ERR, 5), (SpyProcessor) rec -> {
                if (rec.get(ERR) == null) {
                    calls.end(future(dyn, rec.get(OP)), null);
                }
                return rec;
            })
            .onReturn((SpyProcessor) rec -> {
                Object error = rec.get(ERR);
                Object future = error instanceof Throwable ? future(dyn, rec.get(OP)) : null;
                if (future instanceof CompletableFuture && ((CompletableFuture<?>) future).isDone()) {
                    calls.end(future, ((CompletableFuture<?>) future).isCompletedExceptionally()
                        ? (Throwable) error : null);
                }
                return rec;
            }));
    }

    /** The future of a 15.2 operation, the key of its Async Span; null when it cannot be had. */
    private static Object future(Dyn dyn, Object operation) {
        return operation != null ? dyn.call(operation, "asCompletableFuture") : null;
    }
}
