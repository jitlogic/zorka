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
package com.jitlogic.zorka.instrument.messaging;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * A RabbitMQ 4 AMQP 1.0 address in the v2 form: {@code /queues/<q>} names a queue, {@code /exchanges/<e>} an
 * exchange and {@code /exchanges/<e>/<routing key>} an exchange with a routing key; each part is percent-encoded
 * UTF-8. Any other address (another broker's, or a malformed one) keeps its text as the name. Pure, never throws.
 */
public final class AmqpAddress {

    private static final String QUEUES = "/queues/";
    private static final String EXCHANGES = "/exchanges/";

    private final String name;
    private final String routingKey;
    private final boolean queue;

    private AmqpAddress(String name, String routingKey, boolean queue) {
        this.name = name;
        this.routingKey = routingKey;
        this.queue = queue;
    }

    /** @return the parsed address; a null address gives one with a null name */
    public static AmqpAddress parse(String address) {
        if (address == null) {
            return new AmqpAddress(null, null, false);
        }
        if (address.startsWith(QUEUES)) {
            String q = decode(address.substring(QUEUES.length()));
            return q != null && !q.isEmpty() ? new AmqpAddress(q, null, true) : new AmqpAddress(address, null, false);
        }
        if (address.startsWith(EXCHANGES)) {
            String part = address.substring(EXCHANGES.length());
            String key = null;
            int slash = part.indexOf('/');
            if (slash >= 0) {
                key = part.substring(slash + 1);
                part = part.substring(0, slash);
            }
            String ex = decode(part);
            if (ex == null || ex.isEmpty()) {
                return new AmqpAddress(address, null, false);
            }
            String rk = null;
            if (key != null && !key.isEmpty()) {
                String d = decode(key);
                rk = d != null ? d : key;
            }
            return new AmqpAddress(ex, rk, false);
        }
        return new AmqpAddress(address, null, false);
    }

    /** @return the queue or exchange (decoded), any other address as given; null for a null address */
    public String name() {
        return name;
    }

    /** @return the routing key of an exchange address (decoded; as given when malformed), else null */
    public String routingKey() {
        return routingKey;
    }

    /** @return true for a {@code /queues/} address */
    public boolean queue() {
        return queue;
    }

    /** Percent-decodes UTF-8 ({@code +} stays as it is); null for a malformed part. */
    public static String decode(String s) {
        if (s == null) {
            return null;
        }
        if (s.indexOf('%') < 0) {
            return s;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '%') {
                if (i + 2 >= s.length()) {
                    return null;
                }
                int hi = Character.digit(s.charAt(i + 1), 16);
                int lo = Character.digit(s.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) {
                    return null;
                }
                bytes.write((hi << 4) | lo);
                i += 2;
            } else if (c < 0x80) {
                bytes.write(c);
            } else {
                byte[] b = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                bytes.write(b, 0, b.length);
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray()))
                .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }
}
