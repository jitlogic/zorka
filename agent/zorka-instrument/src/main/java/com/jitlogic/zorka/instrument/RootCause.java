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
/**
 * One type name to check application objects against: {@link #isA} answered once per class. For the checks made per
 * request or message; keep it in a constant. No class is loaded, so a library that is not on the application's class
 * path is never touched; the answers are kept with the checked classes and refer to no class.
 */
package com.jitlogic.zorka.instrument;

/** The root cause of an application's exception, as the Probes report it in {@code error.type}. */
public final class RootCause {

    /** Most causes followed: a chain may be a cycle. */
    private static final int MAX_CAUSES = 16;

    private RootCause() {
    }

    /**
     * The class name of the deepest cause of {@code error}; of the cause found so far when a {@code getCause} throws.
     * Never throws.
     *
     * @return null when {@code error} is no {@code Throwable}
     */
    public static String typeOf(Object error) {
        if (!(error instanceof Throwable)) {
            return null;
        }
        Throwable c = (Throwable) error;
        try {
            for (int i = 0; i < MAX_CAUSES; i++) {
                Throwable next = c.getCause();
                if (next == null || next == c) {
                    break;
                }
                c = next;
            }
        } catch (Throwable e) {
            // the cause found so far
        }
        return c.getClass().getName();
    }
}
