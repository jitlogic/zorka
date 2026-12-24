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
package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;

import java.nio.charset.StandardCharsets;

/**
 * {@link CarrierAccess} on kafka-clients' {@code org.apache.kafka.common.header.Headers} of producer and consumer
 * records: {@code get} is the UTF-8 value of {@code lastHeader(name)} (null without the header or its value),
 * {@code set} is {@code add(name, UTF-8 bytes)} through {@link Dyn#callOrThrow}, so the
 * {@code IllegalStateException} of read-only headers (a record already sent) reaches the tracer, which skips the
 * carrier. Header names are used as given (exact lower-case names). A caller that reads several headers of one record
 * passes a {@link KafkaHeadersView} of them to {@code get}; {@code set} takes only the headers themselves.
 */
public final class KafkaHeadersCarrier implements CarrierAccess {

    private final Dyn dyn;
    private final DynView<KafkaHeadersView> headersView;
    private final DynView<KafkaHeaderView> headerView;

    public KafkaHeadersCarrier(Dyn dyn) {
        this.dyn = dyn;
        this.headersView = dyn.view(KafkaHeadersView.class);
        this.headerView = dyn.view(KafkaHeaderView.class);
    }

    @Override
    public String get(Object carrier, String name) {
        KafkaHeadersView headers = headersView.of(carrier);
        KafkaHeaderView header = headers != null ? headerView.of(headers.lastHeader(name)) : null;
        byte[] value = header != null ? header.value() : null;
        return value != null ? new String(value, StandardCharsets.UTF_8) : null;
    }

    @Override
    public void set(Object carrier, String name, String value) {
        dyn.callOrThrow(carrier, "add", name, value.getBytes(StandardCharsets.UTF_8));
    }
}
