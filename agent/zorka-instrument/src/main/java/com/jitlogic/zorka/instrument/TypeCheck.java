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
package com.jitlogic.zorka.instrument;

/**
 * One type name to check application objects against: {@link #isA} answered once per class. For the checks made per
 * request or message; keep it in a constant. No class is loaded, so a library that is not on the application's class
 * path is never touched; the answers are kept with the checked classes and refer to no class.
 */
public final class TypeCheck {

    private final String name;

    private final ClassValue<Boolean> answers = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return isA(type, name);
        }
    };

    private TypeCheck(String name) {
        this.name = name;
    }

    /** @return the check for a class name */
    public static TypeCheck of(String name) {
        return new TypeCheck(name);
    }

    /** @return the class name */
    public String name() {
        return name;
    }

    /** @return true when the object's class, a superclass or any interface of them has the name */
    public boolean is(Object obj) {
        return obj != null && answers.get(obj.getClass());
    }

    /** @return true when the class, a superclass or any interface of them has the name */
    public boolean matches(Class<?> type) {
        return answers.get(type);
    }

    /** @return true when the object's class, a superclass or any interface of them has the name (a walk per call) */
    public static boolean isA(Object obj, String name) {
        return obj != null && isA(obj.getClass(), name);
    }

    /** @return true when the class, a superclass or any interface of them has the name (a walk per call) */
    public static boolean isA(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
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
