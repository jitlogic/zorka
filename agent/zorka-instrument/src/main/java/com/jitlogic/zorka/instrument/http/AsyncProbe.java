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
package com.jitlogic.zorka.instrument.http;

import java.util.Map;

/**
 * A container's answer about a request's async state, read from a begin point's record (through {@code Dyn}): "async
 * started" at the return of a dispatch, or "a genuine redispatch" at the entry of a dispatch on an open key. Called
 * only where {@link HttpModule}'s servlet-async processors need it; a throwing probe counts as {@code false}.
 */
@FunctionalInterface
public interface AsyncProbe {

    /** @return the container's answer for the request of the record */
    boolean test(Map<String, Object> rec);
}
