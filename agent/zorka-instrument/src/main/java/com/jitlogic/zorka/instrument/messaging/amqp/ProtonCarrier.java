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
package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;

import java.nio.charset.StandardCharsets;

/**
 * {@link CarrierAccess} on the application properties of a Qpid ProtonJ2 {@code Message}: {@code get} is
 * {@code property(name)} as a String ({@code byte[]} read as UTF-8), {@code set} is {@code property(name, value)}.
 * A read that fails gives no value; a write that fails (a {@code ClientException} of a message that can no longer be
 * changed) throws to the tracer, which skips the carrier.
 */
public final class ProtonCarrier implements CarrierAccess {

    private final Dyn dyn;

    public ProtonCarrier(Dyn dyn) {
        this.dyn = dyn;
    }

    @Override
    public String get(Object carrier, String name) {
        if (carrier == null) {
            return null;
        }
        try {
            Object v = dyn.callOrThrow(carrier, "property", name);
            if (v instanceof byte[]) {
                return new String((byte[]) v, StandardCharsets.UTF_8);
            }
            return v != null ? v.toString() : null;
        } catch (Throwable e) {
            return null;
        }
    }

    @Override
    public void set(Object carrier, String name, String value) {
        dyn.callOrThrow(carrier, "property", name, value);
    }
}
