/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.spring.resilience;

/** Names of retried (and otherwise guarded) operations. */
public final class ResilienceNames {

    private ResilienceNames() {
    }

    /**
     * A qualified name without its package: everything from the first {@code /} goes (the number of a lambda's
     * class), then the leading segments that start with a lower-case letter, when one that does not follows.
     *
     * @return the shortened name; null for null
     */
    public static String simple(String name) {
        if (name == null) {
            return null;
        }
        int slash = name.indexOf('/');
        String cut = slash < 0 ? name : name.substring(0, slash);
        int start = 0;
        while (start < cut.length()) {
            char first = cut.charAt(start);
            if (first != '.' && !Character.isLowerCase(first)) {
                return cut.substring(start);
            }
            int dot = cut.indexOf('.', start);
            if (dot < 0) {
                break;
            }
            start = dot + 1;
        }
        return cut;
    }
}
