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

package com.jitlogic.zorka.instrument.http;

import java.util.Map;

/**
 * The open client request of one thread: begun by an outer begin point or, without one, by a wire client. Used by
 * its thread only.
 */
final class ClientSlot {

    final long start;
    final String method;
    final String address;
    /** True when a wire record owns the slot (no outer begin point). */
    final boolean wire;
    /** True when the outer begin point holds no request headers: every wire attempt injects. */
    final boolean injectAtWire;
    final boolean traced;

    /** Wire calls made for this request. */
    int attempts;
    /** Last status a wire record reported (an inner wire end). */
    Object wireStatus;
    /** Trace context headers of the client Span, made once when the wire calls inject; null when they do not. */
    Map<String, String> ctxHeaders;

    ClientSlot(long start, String method, String address, boolean wire, boolean injectAtWire, boolean traced) {
        this.start = start;
        this.method = method;
        this.address = address;
        this.wire = wire;
        this.injectAtWire = injectAtWire;
        this.traced = traced;
        this.attempts = wire ? 1 : 0;
    }
}
