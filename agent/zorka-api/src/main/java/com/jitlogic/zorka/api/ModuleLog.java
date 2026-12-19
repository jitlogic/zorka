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
 * Logging of a Module: messages go to the agent's own log, so a Module never touches the logging library of the
 * application or the agent's relocated one.
 *
 * <p>A message may contain {@code {}} placeholders, filled in order from {@code args} as slf4j does; {@code %} has no
 * special meaning. When the last argument is a {@link Throwable}, it is not used for formatting: its stack trace is
 * logged with the message.</p>
 */
public interface ModuleLog {

    /** @return true when {@link #debug(String, Object...)} messages are logged. */
    boolean isDebugEnabled();

    void debug(String message, Object... args);

    void info(String message, Object... args);

    void warn(String message, Object... args);

    void error(String message, Object... args);
}
