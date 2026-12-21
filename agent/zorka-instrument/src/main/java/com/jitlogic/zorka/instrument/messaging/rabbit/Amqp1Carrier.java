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
package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.nio.charset.StandardCharsets;

import static com.jitlogic.zorka.instrument.messaging.MessagingTypes.isA;

/**
 * {@link CarrierAccess} on the application properties of a RabbitMQ AMQP 1.0 client {@code Message}
 * ({@code com.rabbitmq.client.amqp.Message}, recognized by name; its implementation class is not public, so every
 * call goes through {@link Dyn} and the interface): {@code get} is {@code property(name)} as a String (a
 * {@code byte[]} read as UTF-8) and never throws; {@code set} is {@code property(name, String)} and throws for
 * anything that is not such a message, or when the message refuses the write, so that the tracer skips the carrier.
 */
public final class Amqp1Carrier implements CarrierAccess {

    static final String MESSAGE = "com.rabbitmq.client.amqp.Message";

    private final Dyn dyn;

    public Amqp1Carrier(Dyn dyn) {
        this.dyn = dyn;
    }

    @Override
    public String get(Object carrier, String name) {
        return isA(carrier, MESSAGE) ? read(carrier, name) : null;
    }

    /** {@code property(name)} of a message as a String; null when that fails. */
    private String read(Object msg, String name) {
        try {
            Object v = dyn.callOrThrow(msg, "property", name);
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
        if (!isA(carrier, MESSAGE)) {
            throw new UnsupportedOperationException("not an AMQP 1.0 client message");
        }
        dyn.callOrThrow(carrier, "property", name, value);
    }

    /**
     * @return copies the trace context headers ({@link Tracer#CTX_HEADERS}) of the message in {@code field} into
     *         the record as Strings, for {@code dtraceInput}; never throws
     */
    static SpyProcessor headersInto(final Amqp1Carrier carrier, final String field) {
        return rec -> {
            try {
                Object msg = rec.get(field);
                if (isA(msg, MESSAGE)) {
                    for (String name : Tracer.CTX_HEADERS) {
                        String v = carrier.read(msg, name);
                        if (v != null) {
                            rec.put(name, v);
                        }
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }
}
