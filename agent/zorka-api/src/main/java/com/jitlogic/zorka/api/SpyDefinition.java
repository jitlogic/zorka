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
 * Description of one instrumentation: which methods are instrumented, what is fetched from them and how the
 * resulting records are processed. Created by {@link Spy#instrument(String)}, registered with
 * {@link Spy#add(SpyDefinition...)}.
 *
 * <p>Definitions are immutable: every configuring method returns a new definition and leaves the receiver
 * unchanged.</p>
 */
public interface SpyDefinition {

    /**
     * @return name given when the definition was created.
     */
    String getName();

    /**
     * Declares what is fetched and processed when a method is entered.
     *
     * @param args probes and processors, run in the given order
     * @return new definition
     */
    SpyDefinition onEnter(SpyDefArg... args);

    /**
     * Declares what is fetched and processed when a method returns normally.
     *
     * @param args probes and processors, run in the given order
     * @return new definition
     */
    SpyDefinition onReturn(SpyDefArg... args);

    /**
     * Declares what is fetched and processed when a method exits with an exception.
     *
     * @param args probes and processors, run in the given order
     * @return new definition
     */
    SpyDefinition onError(SpyDefArg... args);

    /**
     * Declares what is processed when the record is submitted, after the method has finished.
     *
     * @param args processors, run in the given order
     * @return new definition
     */
    SpyDefinition onSubmit(SpyDefArg... args);

    /**
     * Selects the classes and methods to instrument.
     *
     * @param matchers matchers created by {@link Spy}
     * @return new definition
     */
    SpyDefinition include(SpyMatcher... matchers);

    /**
     * Sets the re-entry guard of this definition. On one thread, a call that starts while a call of a Probe with the
     * same guard name is still active is an inner call: all stages of the inner call skip their processors. The
     * guard is shared by name across definitions and Modules; the tracer is not affected, so an inner call stays a
     * plain Method Call. One guard name per method invocation: a second definition with the same guard on the same
     * method counts as an inner call, so only the first one runs its processors.
     *
     * @param name guard name, not null or empty
     * @return new definition
     * @throws IllegalArgumentException if the name is null or empty
     */
    SpyDefinition guard(String name);
}
