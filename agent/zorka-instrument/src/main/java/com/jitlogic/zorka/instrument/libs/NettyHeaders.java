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

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;

/**
 * {@link CarrierAccess} over Netty's {@code HttpHeaders} (Reactor Netty's {@code requestHeaders()}): {@code get} is
 * {@code HttpHeaders.get(name)} through {@link Dyn} (case-insensitive in Netty), {@code null} when it cannot be read.
 * Read-only (a server's request), {@code set} does nothing; writable (a client's request not sent yet), it is
 * {@code HttpHeaders.set(name, value)}.
 */
final class NettyHeaders implements CarrierAccess {

    private final Dyn dyn;
    private final boolean writable;

    NettyHeaders(Dyn dyn) {
        this(dyn, false);
    }

    NettyHeaders(Dyn dyn, boolean writable) {
        this.dyn = dyn;
        this.writable = writable;
    }

    @Override
    public String get(Object carrier, String name) {
        if (carrier == null || name == null) {
            return null;
        }
        try {
            Object v = dyn.as(NettyHeadersView.class, carrier).get(name);
            return v != null ? v.toString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public void set(Object carrier, String name, String value) {
        if (writable && carrier != null && name != null && value != null) {
            dyn.callOrThrow(carrier, "set", name, value);
        }
    }
}
