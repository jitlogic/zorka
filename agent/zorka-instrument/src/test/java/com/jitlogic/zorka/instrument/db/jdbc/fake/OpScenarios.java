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
package com.jitlogic.zorka.instrument.db.jdbc.fake;

import java.util.concurrent.Callable;

/**
 * The upper layers of the logical-operation tests: static methods the Probes of {@code JdbcOpTestModule} hook. What a
 * layer does is its {@code body}, so tests nest layers and {@link JdbcScenarios} calls as they need.
 */
public final class OpScenarios {

    private OpScenarios() {
    }

    public static Object outer(Object a, Object b, Callable<?> body) throws Exception {
        return body.call();
    }

    public static Object inner(Object b, Object c, Callable<?> body) throws Exception {
        return body.call();
    }

    public static Object deep(Object d, Callable<?> body) throws Exception {
        return body.call();
    }

    /** Its Probe opens a frame and never closes it. */
    public static Object unclosed(Object u, Callable<?> body) throws Exception {
        return body.call();
    }

    /** Its Probe replaces the frame token with what the method returned or threw. */
    public static Object damaged(Object token) {
        if (token instanceof RuntimeException) {
            throw (RuntimeException) token;
        }
        return token;
    }
}
