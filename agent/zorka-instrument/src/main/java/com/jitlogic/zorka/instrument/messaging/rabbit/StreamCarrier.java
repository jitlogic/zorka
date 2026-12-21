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

import java.util.Map;

import static com.jitlogic.zorka.instrument.messaging.MessagingTypes.isA;

/**
 * {@link CarrierAccess} on the application properties of a RabbitMQ stream-client {@code Message}
 * ({@code com.rabbitmq.stream.Message}, recognized by name; the codecs' message classes are not public, so every
 * call goes through {@link Dyn}). Neither method throws.
 * <ul>
 *   <li>{@code get}: {@code getApplicationProperties().get(name)} as a String ({@code toString()}, a {@code byte[]}
 *       as UTF-8); null when the message has no application properties.</li>
 *   <li>{@code set}: into the map the codec encodes: the {@code message} field of the Qpid Proton codec's wrapper
 *       (stream-client 0.8.0 to 1.6.0) holds the proton message whose {@code getApplicationProperties().getValue()}
 *       is encoded, while the wrapper's own {@code getApplicationProperties()} is a lazy copy a write into which is
 *       lost; any other message (1.12.0's) returns the encoded map from {@code getApplicationProperties()}. A
 *       message built without application properties has no map on any version: nothing is written, and the
 *       consumer gets no context.</li>
 * </ul>
 */
public final class StreamCarrier implements CarrierAccess {

    static final String MESSAGE = "com.rabbitmq.stream.Message";

    private final Dyn dyn;

    public StreamCarrier(Dyn dyn) {
        this.dyn = dyn;
    }

    @Override
    public String get(Object carrier, String name) {
        try {
            if (!isA(carrier, MESSAGE)) {
                return null;
            }
            Object props = dyn.call(carrier, "getApplicationProperties");
            return props instanceof Map ? RabbitCarrier.text(((Map<?, ?>) props).get(name)) : null;
        } catch (Throwable e) {
            return null;
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void set(Object carrier, String name, String value) {
        try {
            if (!isA(carrier, MESSAGE)) {
                return;
            }
            Object map = encodedProperties(carrier);
            if (map instanceof Map) {
                ((Map<Object, Object>) map).put(name, value);
            }
        } catch (Throwable e) {
            // nothing is written, never into the application
        }
    }

    /** The application properties map the codec will encode, or null. */
    private Object encodedProperties(Object msg) {
        Object inner = dyn.get(msg, "message");
        if (inner == null && msg.getClass().getName().contains("QpidProton")) {
            inner = dyn.field(msg, "message");
        }
        if (inner != null) {
            Object props = dyn.call(inner, "getApplicationProperties");
            Object value = props != null ? dyn.call(props, "getValue") : null;
            if (value instanceof Map) {
                return value;
            }
        }
        Object own = dyn.call(msg, "getApplicationProperties");
        return own instanceof Map ? own : null;
    }

    /**
     * @return copies the trace context headers ({@link Tracer#CTX_HEADERS}) of the message in {@code field} into
     *         the record as Strings, for {@code dtraceInput}; never throws
     */
    static SpyProcessor headersInto(final StreamCarrier carrier, final String field) {
        return rec -> {
            try {
                Object msg = rec.get(field);
                if (isA(msg, MESSAGE)) {
                    for (String name : Tracer.CTX_HEADERS) {
                        String v = carrier.get(msg, name);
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
