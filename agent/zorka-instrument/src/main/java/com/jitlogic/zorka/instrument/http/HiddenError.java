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

/**
 * An exception (with its causes) whose message no record may hold ({@link HttpModule#F_HIDE_MESSAGE}), in a
 * {@link RequestRegistry} under each of them. It stays as long as the application holds the exception; a full
 * registry drops all of them for a new one, and their messages are recorded again, unless
 * {@code tracer.exception.message.exclude} names them.
 */
final class HiddenError extends RegistryEntry {

    @Override
    boolean expirable() {
        return false;
    }

    /** One key collected (a wrapper dropped by the application) says nothing about the others. */
    @Override
    boolean lostWithKey() {
        return false;
    }

    @Override
    boolean evictable() {
        return true;
    }
}
