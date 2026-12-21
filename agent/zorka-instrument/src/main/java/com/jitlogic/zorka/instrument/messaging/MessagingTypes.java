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

/**
 * Type checks of application objects by class name, for the messaging Probes: no class is loaded, so a library
 * that is not on the application's class path is never touched.
 */
public final class MessagingTypes {

    private MessagingTypes() {
    }

    /** @return true when the object's class, a superclass or any interface of them has the name */
    public static boolean isA(Object obj, String name) {
        if (obj == null) {
            return false;
        }
        for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
            if (name.equals(c.getName()) || hasInterface(c, name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasInterface(Class<?> c, String name) {
        for (Class<?> i : c.getInterfaces()) {
            if (name.equals(i.getName()) || hasInterface(i, name)) {
                return true;
            }
        }
        return false;
    }
}
