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

import java.nio.ByteBuffer;

/**
 * {@link CarrierAccess} on an inbound {@code io.rsocket.Payload}: reads its metadata as composite metadata through
 * {@code getMetadata()}, a {@link ByteBuffer} view that leaves the payload's reference counts as they are. The Zipkin
 * tracing entry answers {@code b3} and {@code x-b3-*}, an entry named after a header answers that header. A released
 * payload, one without metadata or with metadata that is not composite reads as having no context. Read only:
 * {@code set} throws.
 */
final class RSocketPayloadCarrier implements CarrierAccess {

    private final Dyn dyn;

    RSocketPayloadCarrier(Dyn dyn) {
        this.dyn = dyn;
    }

    @Override
    public String get(Object carrier, String name) {
        // the Module passes the metadata it has already read; a payload is read here
        return carrier instanceof RSocketMetadata ? ((RSocketMetadata) carrier).header(name)
            : read(dyn, carrier).header(name);
    }

    @Override
    public void set(Object carrier, String name, String value) {
        throw new UnsupportedOperationException("inbound RSocket payloads are read only");
    }

    /**
     * Reads the metadata of a payload; never throws.
     *
     * @return what the metadata holds, {@link RSocketMetadata#EMPTY} when it cannot be read
     */
    static RSocketMetadata read(Dyn dyn, Object payload) {
        if (payload == null) {
            return RSocketMetadata.EMPTY;
        }
        try {
            if (!Boolean.TRUE.equals(dyn.callOrThrow(payload, "hasMetadata"))) {
                return RSocketMetadata.EMPTY;
            }
            Object md = dyn.callOrThrow(payload, "getMetadata");
            return md instanceof ByteBuffer ? RSocketMetadata.parse((ByteBuffer) md) : RSocketMetadata.EMPTY;
        } catch (RuntimeException | LinkageError e) {
            // a released payload (IllegalReferenceCountException) or a broken one: no context, no route
            return RSocketMetadata.EMPTY;
        }
    }
}
