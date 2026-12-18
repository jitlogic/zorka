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


package com.jitlogic.zorka.core.dyn;

import java.util.Map;

/**
 * Defines one glue class. The parent is the loader of the receiver class, so the glue sees the receiver's
 * supertypes; the agent classes and interfaces the glue needs are returned by exact name, whatever the parent sees.
 * Nothing else keeps the loader alive but its glue class, so it goes away with the receiver's loader.
 */
final class GlueLoader extends ClassLoader {

    private final Map<String, Class<?>> bridged;

    GlueLoader(ClassLoader parent, Map<String, Class<?>> bridged) {
        super(parent);
        this.bridged = bridged;
    }

    Class<?> define(String name, byte[] bytes) {
        return defineClass(name, bytes, 0, bytes.length);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        Class<?> c = bridged.get(name);
        return c != null ? c : super.loadClass(name, resolve);
    }
}
