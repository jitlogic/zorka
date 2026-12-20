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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.Map;

/**
 * Drops the record of a {@code ClientCall.start} whose listener wraps one that holds an open {@code grpc} Async
 * Span: grpc-java's {@code DelayedClientCall} starts the real call later on another thread with a
 * {@code DelayedListener} (field {@code realListener}) around the listener it got, and that call is already traced.
 * The listener it got may be the stub's listener wrapped by client interceptors, so the forwarding listeners are
 * followed through their field {@code delegate} (at most 8 steps).
 */
final class GrpcDelayedStart implements SpyProcessor {

    private static final int MAX_STEPS = 8;

    private final Dyn dyn;
    private final Tracer tracer;
    private final String listenerField;

    GrpcDelayedStart(Dyn dyn, Tracer tracer, String listenerField) {
        this.dyn = dyn;
        this.tracer = tracer;
        this.listenerField = listenerField;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object l = dyn.get(record.get(listenerField), "realListener");
        for (int i = 0; i <= MAX_STEPS && l != null; i++) {
            if (tracer.asyncSpanGet(l, "rpc.system") != null) {
                return null;
            }
            l = dyn.get(l, "delegate");
        }
        return record;
    }
}
