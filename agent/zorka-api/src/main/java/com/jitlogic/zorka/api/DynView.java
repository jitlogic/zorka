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

package com.jitlogic.zorka.api;

/**
 * A handle that reads application objects one way, made once by {@link Dyn#view}, {@link Dyn#fieldView} or
 * {@link Dyn#pathView} and kept in a final field of a processor on a hot path. Safe for use by several threads. It
 * remembers the class of the objects it is given, without keeping that class or its class loader alive, so it is fastest
 * when they are mostly of one class.
 *
 * @param <T> what the handle answers with
 * @since 1.2
 */
public interface DynView<T> {

    /**
     * @param obj application object
     * @return its view, or the value of its field or path; {@code null} for a null {@code obj}
     */
    T of(Object obj);
}
