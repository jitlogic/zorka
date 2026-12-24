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
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import com.jitlogic.zorka.instrument.TypeCheck;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@link CarrierAccess} on the headers of a RabbitMQ message: a Spring AMQP {@code Message}, its
 * {@code MessageProperties}, a {@code java.util.Map} of headers or an amqp-client {@code BasicProperties}, all read
 * through {@link Dyn} and recognized by class name (no class loading). {@code get} returns the header's
 * {@code toString()} (a {@code LongString} is its UTF-8 text) or a {@code byte[]} read as UTF-8.
 *
 * <p>{@code set} writes only into Spring's per-message headers map; for any other carrier it throws
 * {@link UnsupportedOperationException}, which the tracer treats as a read-only carrier: {@code BasicProperties} are
 * immutable and their headers map may be shared by the application between messages or threads, so the agent never
 * writes it. The amqp-client publish Probe therefore never injects into them: it only reads them
 * ({@code linkFrom}).</p>
 */
public final class RabbitCarrier implements CarrierAccess {

    static final TypeCheck SPRING_MESSAGE = TypeCheck.of("org.springframework.amqp.core.Message");
    static final TypeCheck SPRING_PROPERTIES =
        TypeCheck.of("org.springframework.amqp.core.MessageProperties");
    static final TypeCheck BASIC_PROPERTIES = TypeCheck.of("com.rabbitmq.client.BasicProperties");

    private final Dyn dyn;
    private final DynView<RabbitMessageView> messageView;
    private final DynView<RabbitHeadersView> headersView;

    public RabbitCarrier(Dyn dyn) {
        this.dyn = dyn;
        this.messageView = dyn.view(RabbitMessageView.class);
        this.headersView = dyn.view(RabbitHeadersView.class);
    }

    @Override
    public String get(Object carrier, String name) {
        try {
            Map<?, ?> h = headers(carrier);
            return h != null ? text(h.get(name)) : null;
        } catch (Throwable e) {
            return null;
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void set(Object carrier, String name, String value) {
        Object props = carrier;
        if (SPRING_MESSAGE.is(carrier)) {
            props = dyn.callOrThrow(carrier, "getMessageProperties");
        }
        if (!SPRING_PROPERTIES.is(props)) {
            throw new UnsupportedOperationException("not a Spring message: headers are not written");
        }
        Object h = dyn.callOrThrow(props, "getHeaders");
        if (!(h instanceof Map)) {
            throw new UnsupportedOperationException("no headers map");
        }
        ((Map<Object, Object>) h).put(name, value);
    }

    /**
     * @return the headers map of a carrier (a Spring message, its properties, a map, {@code BasicProperties}), or
     *         null; a getter that throws gives null
     */
    Map<?, ?> headers(Object carrier) {
        if (carrier == null) {
            return null;
        }
        if (carrier instanceof Map) {
            return (Map<?, ?>) carrier;
        }
        Object props = carrier;
        if (SPRING_MESSAGE.is(carrier)) {
            props = messageView.of(carrier).getMessageProperties();
        }
        if (SPRING_PROPERTIES.is(props) || BASIC_PROPERTIES.is(props)) {
            Object h = headersView.of(props).getHeaders();
            return h instanceof Map ? (Map<?, ?>) h : null;
        }
        return null;
    }

    /** A header value as a String: {@code toString()}, a {@code byte[]} as UTF-8; null when that fails. */
    static String text(Object v) {
        try {
            if (v instanceof byte[]) {
                return new String((byte[]) v, StandardCharsets.UTF_8);
            }
            return v != null ? v.toString() : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * @return copies the trace context headers ({@link Tracer#CTX_HEADERS} and {@code uberctx-*}) of the carrier in
     *         {@code field} into the record as Strings, for {@code dtraceInput}; never throws
     */
    static SpyProcessor headersInto(final RabbitCarrier carrier, final String field) {
        return rec -> {
            try {
                Map<?, ?> h = carrier.headers(rec.get(field));
                if (h == null || h.isEmpty()) {
                    return rec;
                }
                List<Map.Entry<?, ?>> entries = new ArrayList<Map.Entry<?, ?>>(h.entrySet());
                for (Map.Entry<?, ?> e : entries) {
                    Object k = e.getKey();
                    if (k instanceof String
                        && (Tracer.CTX_HEADERS.contains(k) || ((String) k).startsWith(Tracer.DH_UBER_CTX))) {
                        String v = text(e.getValue());
                        if (v != null) {
                            rec.put((String) k, v);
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
