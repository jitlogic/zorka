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

import com.jitlogic.zorka.api.SpyProcessor;

/**
 * The label of a messaging destination: a temporary or anonymous destination (a JMS temporary queue, a Rabbit
 * server-named reply queue) has a generated name that differs per connection, so metrics label it
 * {@link #TEMPORARY} instead. Spans keep the real name and carry the flags as attributes
 * ({@code messaging.destination.temporary}, {@code messaging.destination.anonymous}) themselves.
 */
public final class MessagingDestinations {

    /** The value of {@code messaging.destination.name} for a temporary or anonymous destination. */
    public static final String TEMPORARY = "(temporary)";

    private MessagingDestinations() {
    }

    /** @return {@link #TEMPORARY} when either flag is set, else the name (null stays null) */
    public static String label(String name, boolean temporary, boolean anonymous) {
        return temporary || anonymous ? TEMPORARY : name;
    }

    /**
     * Puts the label of the destination into {@code dstField}: the name in {@code nameField} unless the
     * {@code Boolean} in {@code temporaryField} or {@code anonymousField} is true. A flag field that is missing, null
     * or anything but a {@code Boolean} (or the String {@code "true"}, as attributes read back from an Async Span may
     * be) counts as false. Never throws.
     */
    public static SpyProcessor labelInto(final String dstField, final String nameField, final String temporaryField,
                                         final String anonymousField) {
        return rec -> {
            try {
                Object name = rec.get(nameField);
                rec.put(dstField, label(name != null ? name.toString() : null,
                    flag(rec.get(temporaryField)), flag(rec.get(anonymousField))));
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    private static boolean flag(Object v) {
        return Boolean.TRUE.equals(v) || "true".equals(v);
    }
}
