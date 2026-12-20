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

import java.util.Map;

/**
 * Puts {@code RPC_SERVICE} and {@code RPC_METHOD} of a gRPC call, from {@code MethodDescriptor.getFullMethodName()}
 * ({@code <package.Service>/<Method>}) split at the last {@code /}. On the server the descriptor is
 * {@code getMethodDescriptor()} of the call; on the client it is the field {@code method} of the first call found by
 * following {@code delegate()} from the outermost one (at most 8 steps), as no public accessor exists. Nothing is put
 * when none is found.
 */
final class GrpcMethodName implements SpyProcessor {

    private static final int MAX_STEPS = 8;

    private final Dyn dyn;
    private final String srcField;
    private final boolean followDelegates;

    GrpcMethodName(Dyn dyn, String srcField, boolean followDelegates) {
        this.dyn = dyn;
        this.srcField = srcField;
        this.followDelegates = followDelegates;
    }

    @Override
    public Map<String, Object> process(Map<String, Object> record) {
        Object call = record.get(srcField);
        String full = null;
        if (!followDelegates) {
            full = fullName(dyn.call(call, "getMethodDescriptor"));
        } else {
            for (int i = 0; i <= MAX_STEPS && call != null && full == null; i++) {
                full = fullName(dyn.get(call, "method"));
                if (full == null) {
                    call = dyn.call(call, "delegate");
                }
            }
        }
        if (full != null) {
            int ix = full.lastIndexOf('/');
            record.put("RPC_SERVICE", ix > 0 ? full.substring(0, ix) : null);
            record.put("RPC_METHOD", full.substring(ix + 1));
        }
        return record;
    }

    private String fullName(Object descriptor) {
        Object n = descriptor != null ? dyn.call(descriptor, "getFullMethodName") : null;
        return n instanceof String ? (String) n : null;
    }
}
