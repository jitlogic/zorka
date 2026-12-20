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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.metrics;

import java.util.Map;

/** Reads label values from record fields. */
final class Labels {

    private Labels() {
    }

    /**
     * @return the {@code toString()} of each field (null for a null value), or null when a field is missing from
     *         the record; may throw what {@code toString()} throws
     */
    static String[] fetch(Map<String, Object> record, String[] fields) {
        String[] values = new String[fields.length];
        for (int i = 0; i < fields.length; i++) {
            Object v = record.get(fields[i]);
            if (v == null) {
                if (!record.containsKey(fields[i])) {
                    return null;
                }
            } else {
                values[i] = v.toString();
            }
        }
        return values;
    }
}
