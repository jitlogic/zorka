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

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;

/**
 * Read-only carrier over a javax or jakarta servlet request or response (or any object with
 * {@code getHeader(String)}, such as Catalina's and Jetty's own requests); {@link #set} does nothing.
 */
final class ServletHeaders implements CarrierAccess {

    private final Dyn dyn;

    ServletHeaders(Dyn dyn) {
        this.dyn = dyn;
    }

    @Override
    public String get(Object carrier, String name) {
        Object v = carrier != null ? dyn.as(HeaderView.class, carrier).getHeader(name) : null;
        return v != null ? v.toString() : null;
    }

    @Override
    public void set(Object carrier, String name, String value) {
        // read-only
    }
}
