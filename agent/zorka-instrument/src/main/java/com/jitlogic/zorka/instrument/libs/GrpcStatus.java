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
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.Map;

/**
 * Terminal event of a gRPC call (Module {@code libs/grpc}): passes only a record whose key holds an open {@code grpc}
 * Async Span, and turns the call's {@code io.grpc.Status} into the record fields the end of the Span and the metric
 * take: {@code CODE} (the code's value), and for an error {@code ERR} and {@link Spy#ERROR_TYPE} (the code's name)
 * with the record marked as an error. The label fields {@code RPC_SYSTEM}, {@code RPC_SERVICE}, {@code RPC_METHOD}
 * are put as null, so a Span without one gives the metric no such label instead of no update.
 */
final class GrpcStatus implements SpyProcessor {

    /** Which terminal event, with its own rules. */
    enum Mode {
        /** {@code ServerCall.close}: nothing for a cancelled call; server error codes. */
        SERVER_CLOSE,
        /** {@code ServerStreamListenerImpl.closed}: only a non-OK status; CANCELLED after the deadline is 4. */
        SERVER_CLOSED,
        /** {@code ClientCall.Listener.onClose}: every code but OK is an error. */
        CLIENT_CLOSE,
        /** An exception out of {@code startCall} or {@code start}: an error without a code. */
        THROWN
    }

    private static final int CANCELLED = 1;
    private static final int DEADLINE_EXCEEDED = 4;

    private final Dyn dyn;
    private final Tracer tracer;
    private final Spy spy;
    private final Mode mode;
    private final String keyField;
    private final String statusField;
    private final String listenerField;

    /**
     * @param listenerField for {@link Mode#SERVER_CLOSED}: the {@code ServerStreamListenerImpl}, whose field
     *                      {@code context} holds the call's deadline
     */
    GrpcStatus(Dyn dyn, Tracer tracer, Spy spy, Mode mode, String keyField, String statusField,
               String listenerField) {
        this.dyn = dyn;
        this.tracer = tracer;
        this.spy = spy;
        this.mode = mode;
        this.keyField = keyField;
        this.statusField = statusField;
        this.listenerField = listenerField;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object key = record.get(keyField);
        if (key == null || tracer.asyncSpanGet(key, "rpc.system") == null) {
            return null;
        }
        record.put("RPC_SYSTEM", null);
        record.put("RPC_SERVICE", null);
        record.put("RPC_METHOD", null);
        if (mode == Mode.THROWN) {
            spy.markError(record);
            return record;
        }
        if (mode == Mode.SERVER_CLOSE && Boolean.TRUE.equals(dyn.call(key, "isCancelled"))) {
            return null;
        }
        Object code = statusField != null ? dyn.call(record.get(statusField), "getCode") : null;
        Object v = code != null ? dyn.call(code, "value") : null;
        if (!(v instanceof Integer) || !(code instanceof Enum)) {
            return mode == Mode.SERVER_CLOSED ? null : record;
        }
        int value = (Integer) v;
        String name = ((Enum<?>) code).name();
        if (mode == Mode.SERVER_CLOSED) {
            if (value == 0) {
                return null;
            }
            if (value == CANCELLED && deadlineExpired(record.get(listenerField))) {
                value = DEADLINE_EXCEEDED;
                name = "DEADLINE_EXCEEDED";
            }
        }
        record.put("CODE", value);
        if (mode == Mode.CLIENT_CLOSE ? value != 0 : serverError(value)) {
            record.put("ERR", name);
            record.put(Spy.ERROR_TYPE, name);
            spy.markError(record);
        }
        return record;
    }

    private boolean deadlineExpired(Object listener) {
        Object deadline = dyn.call(dyn.get(listener, "context"), "getDeadline");
        return deadline != null && Boolean.TRUE.equals(dyn.call(deadline, "isExpired"));
    }

    /** Server Span errors of the OTel gRPC conventions: UNKNOWN, DEADLINE_EXCEEDED, UNIMPLEMENTED, INTERNAL, UNAVAILABLE, DATA_LOSS. */
    static boolean serverError(int code) {
        return code == 2 || code == 4 || (code >= 12 && code <= 15);
    }
}
