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
package com.jitlogic.zorka.instrument.jms;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Trace headers as JMS message properties. A JMS property name must be a Java identifier for some clients
 * (Artemis rejects {@code x-b3-traceid}), so {@code -} is written as {@value #DASH}, as OpenTelemetry's JMS
 * instrumentation does; reads try the encoded name first, then the raw one (a peer that wrote raw names).
 *
 * <p>The carrier is a message, or for {@code JMSProducer.send} a {@link #producerAware} pair: its reads look at the
 * producer's own properties first, because the client copies them onto the message only after the Probe ran; writes
 * go to the message. A message that cannot be written (already sent, a rejected name) throws out of {@link #set},
 * and the tracer skips it.</p>
 */
public final class JmsCarrier implements CarrierAccess {

    /** What {@code -} becomes in a property name. */
    public static final String DASH = "__dash__";

    /** The property names of the trace context headers, which are looked up per message. */
    private static final Map<String, String> ENCODED = encodedNames();

    private final Dyn dyn;

    public JmsCarrier(Dyn dyn) {
        this.dyn = dyn;
    }

    /** @return the property name of a header name ({@code -} as {@value #DASH}) */
    public static String encode(String name) {
        String known = ENCODED.get(name);
        return known != null ? known : dashes(name);
    }

    private static String dashes(String name) {
        return name.indexOf('-') < 0 ? name : name.replace("-", DASH);
    }

    private static Map<String, String> encodedNames() {
        Map<String, String> m = new HashMap<String, String>();
        for (String h : Tracer.CTX_HEADERS) {
            m.put(h, dashes(h));
        }
        return m;
    }

    /** The carrier of a {@code JMSProducer.send(Destination, Message)}. */
    static final class ProducerAware {
        final Object producer;
        final Object message;

        ProducerAware(Object producer, Object message) {
            this.producer = producer;
            this.message = message;
        }
    }

    /** @return a carrier that reads the producer's properties, then the message's, and writes the message */
    static Object producerAware(Object producer, Object message) {
        return new ProducerAware(producer, message);
    }

    @Override
    public String get(Object carrier, String name) {
        Object msg = carrier;
        if (carrier instanceof ProducerAware) {
            ProducerAware pa = (ProducerAware) carrier;
            JmsProperties p = dyn.as(JmsProperties.class, pa.producer);
            if (p != null) {
                String enc = encode(name);
                if (p.propertyExists(enc)) {
                    return p.getStringProperty(enc);
                }
                if (!enc.equals(name) && p.propertyExists(name)) {
                    return p.getStringProperty(name);
                }
            }
            msg = pa.message;
        }
        return read(dyn.as(JmsMessage.class, msg), name);
    }

    @Override
    public void set(Object carrier, String name, String value) {
        Object msg = carrier instanceof ProducerAware ? ((ProducerAware) carrier).message : carrier;
        dyn.callOrThrow(msg, "setStringProperty", encode(name), value);
    }

    /** @return the header {@code name} of the message (encoded name first), or null */
    static String read(JmsMessage m, String name) {
        if (m == null) {
            return null;
        }
        String enc = encode(name);
        if (m.propertyExists(enc)) {
            return m.getStringProperty(enc);
        }
        if (!enc.equals(name) && m.propertyExists(name)) {
            return m.getStringProperty(name);
        }
        return null;
    }

    /**
     * @return puts into {@code dst} the carrier of the message in {@code msgField}: the message itself, or with
     *         {@code producerField} (a {@code JMSProducer}) the {@link #producerAware} pair
     */
    static SpyProcessor carrierInto(final String dst, final String producerField, final String msgField) {
        return rec -> {
            Object msg = rec.get(msgField);
            rec.put(dst, producerField != null ? producerAware(rec.get(producerField), msg) : msg);
            return rec;
        };
    }

    /**
     * @return copies the trace headers ({@link Tracer#CTX_HEADERS}) the message in {@code msgField} holds, under an
     *         encoded or the raw name, into the record under their raw names, for {@code dtraceInput}; never throws
     */
    static SpyProcessor headersInto(final Dyn dyn, final String msgField) {
        return rec -> {
            try {
                JmsMessage m = dyn.as(JmsMessage.class, rec.get(msgField));
                if (m != null) {
                    for (String name : Tracer.CTX_HEADERS) {
                        String v = read(m, name);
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

    /**
     * @return {@code AttrCopy} matchers of the trace header properties, raw and encoded, and the Uber baggage
     *         ones: {@code jms.fetch.props} never copies them
     */
    static List<String> contextProperties() {
        List<String> ret = new ArrayList<String>();
        for (String h : Tracer.CTX_HEADERS) {
            ret.add(h);
            if (!encode(h).equals(h)) {
                ret.add(encode(h));
            }
        }
        Collections.sort(ret);
        ret.add("~uberctx(-|" + DASH + ").*");
        return ret;
    }
}
