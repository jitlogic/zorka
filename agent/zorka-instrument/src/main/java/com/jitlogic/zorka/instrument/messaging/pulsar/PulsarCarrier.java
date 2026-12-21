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
package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;

/**
 * {@link CarrierAccess} on pulsar-client message properties.
 * <ul>
 *   <li>{@link #producer}: a message being sent ({@code MessageImpl}). Reads and writes its metadata
 *       ({@code getMessageBuilder()}): {@code getPropertiesCount()}/{@code getPropertyAt(i)} and
 *       {@code addProperty().setKey(k).setValue(v)}; never {@code getProperties()}/{@code getProperty()}, which cache
 *       the map on first call (a property added later would be missing from it). A failing write reaches the caller,
 *       so the tracer skips the carrier.</li>
 *   <li>{@link #consumer}: a received message: {@code Message.getProperty(name)}; read only.</li>
 * </ul>
 */
public final class PulsarCarrier implements CarrierAccess {

    private final Dyn dyn;
    private final boolean producer;

    private PulsarCarrier(Dyn dyn, boolean producer) {
        this.dyn = dyn;
        this.producer = producer;
    }

    /** Carrier of a message being sent. */
    public static PulsarCarrier producer(Dyn dyn) {
        return new PulsarCarrier(dyn, true);
    }

    /** Carrier of a received message. */
    public static PulsarCarrier consumer(Dyn dyn) {
        return new PulsarCarrier(dyn, false);
    }

    @Override
    public String get(Object carrier, String name) {
        if (carrier == null || name == null) {
            return null;
        }
        if (!producer) {
            PulsarMessage m = dyn.as(PulsarMessage.class, carrier);
            return m != null ? m.getProperty(name) : null;
        }
        PulsarOutgoingMessage m = dyn.as(PulsarOutgoingMessage.class, carrier);
        PulsarMetadata md = m != null ? m.getMessageBuilder() : null;
        if (md == null) {
            return null;
        }
        String ret = null;
        int n = md.getPropertiesCount();
        for (int i = 0; i < n; i++) {
            PulsarKeyValue kv = md.getPropertyAt(i);
            if (kv != null && name.equalsIgnoreCase(kv.getKey())) {
                ret = kv.getValue();
            }
        }
        return ret;
    }

    @Override
    public void set(Object carrier, String name, String value) {
        if (!producer) {
            throw new UnsupportedOperationException("a received Pulsar message is read only");
        }
        Object md = dyn.callOrThrow(carrier, "getMessageBuilder");
        if (md == null) {
            throw new IllegalStateException("no message metadata");
        }
        Object kv = dyn.callOrThrow(md, "addProperty");
        if (kv == null) {
            throw new IllegalStateException("no metadata property added");
        }
        dyn.callOrThrow(kv, "setKey", name);
        dyn.callOrThrow(kv, "setValue", value);
    }
}
