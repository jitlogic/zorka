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
 * Safe access to the members of application objects, for Modules that must not link against application
 * classes. Everything is by name, resolved on the runtime class of the object the application handed over.
 *
 * <ul>
 *   <li>No method but {@link #callOrThrow} throws {@code Exception} or {@code LinkageError} to the caller. A null {@code obj} gives
 *       {@code null} ({@link #each} gives an empty {@code Iterable}).</li>
 *   <li>Lookups are cached per class and member, misses included. Only instance members are found.</li>
 *   <li>A method declared by a public supertype is preferred, so non-public receiver classes work without
 *       changing accessibility; otherwise the declared method up the class chain is made accessible once.</li>
 *   <li>One warning per class and member is logged when a member is not found or inaccessible, a lookup hits a
 *       {@code LinkageError}, or a target method throws for the first time ({@link #call} then returns
 *       {@code null}). {@link #get} does not warn about misses: paths probe the way {@code ${...}} does.</li>
 * </ul>
 */
public interface Dyn {

    /**
     * Calls a public or non-public instance method.
     *
     * @param obj  receiver
     * @param name method name
     * @param args arguments; the first method of that name and arity that accepts them is called
     * @return the result, or {@code null} when there is none or the call failed
     */
    Object call(Object obj, String name, Object... args);

    /**
     * Calls a method like {@link #call}, but an exception thrown by the method itself reaches the caller, and is
     * not logged: an unchecked exception or error as it is, a checked one wrapped in
     * {@link java.lang.reflect.UndeclaredThrowableException}. A missing or inaccessible method still gives
     * {@code null} with one warning. For writes whose failure the caller handles, such as {@link CarrierAccess#set}
     * on a read-only carrier.
     *
     * @param obj  receiver
     * @param name method name
     * @param args arguments, as for {@link #call}
     * @return the result, or {@code null} when there is none or the method was not found
     * @since 1.1
     */
    Object callOrThrow(Object obj, String name, Object... args);

    /**
     * Reads an instance field, declared in the class of {@code obj} or up its superclass chain.
     *
     * @return the value, or {@code null}
     */
    Object field(Object obj, String name);

    /**
     * Follows a path of fields, getters, map keys and indexes, with the semantics of {@code ${A.b.c}} in
     * Spy format expressions.
     *
     * @return the value at the end of the path, or {@code null} when any step is missing
     */
    Object get(Object obj, String... path);

    /**
     * Iterates over {@code Iterable}, {@code Iterator}, {@code Enumeration}, object arrays, primitive arrays
     * (boxed) and {@code Map}s (their entry set). Any other object is a single element; {@code null} is empty.
     */
    Iterable<Object> each(Object obj);

    /**
     * Presents an application object as an interface, without linking to the object's class.
     *
     * <p>{@code iface} must be a public local interface (declared by a Module or an Extension, built-in or not,
     * or by the API or the JDK). Its methods take only primitives and JDK types ({@code java.*}, {@code javax.*},
     * {@code Object}) as parameters, and return primitives, JDK types, {@code void} or another such interface;
     * the check runs once per interface. The result is generated glue that calls the same-named methods of
     * {@code obj} directly; {@link java.lang.reflect.Proxy} over {@link #call} is only the fallback when no glue
     * can be defined. A method the object does not have returns {@code null}, or {@code 0} / {@code false} for a
     * primitive, and is reported once; a result that is an application object is wrapped in turn when the method
     * returns an interface.</p>
     *
     * @param iface interface to implement
     * @param obj   object to present; returned as is if it already implements {@code iface}
     * @return an implementation of {@code iface} forwarding to {@code obj}, or {@code null} for a null {@code obj}
     * @throws IllegalArgumentException if {@code iface} is not a public interface or has a method with an
     *                                  unsupported type (a programming error)
     */
    <T> T as(Class<T> iface, Object obj);

    /**
     * A handle for {@link #as} with one interface: {@code view(iface).of(obj)} answers as {@code as(iface, obj)} does,
     * with the same warnings, but looks up neither the interface nor (for objects of one class) the class of
     * {@code obj} on each call. For hot paths: make it once and keep it in a final field.
     *
     * @param iface interface to implement, as for {@link #as}
     * @throws IllegalArgumentException if {@code iface} is not fit for {@link #as}: here, not in {@link DynView#of}
     * @since 1.2
     */
    <T> DynView<T> view(Class<T> iface);

    /**
     * A handle for {@link #field} with one name: {@code fieldView(name).of(obj)} answers as {@code field(obj, name)}
     * does, with the same warnings.
     *
     * @param name field name
     * @since 1.2
     */
    DynView<Object> fieldView(String name);

    /**
     * A handle for {@link #get} with one path: {@code pathView(path).of(obj)} answers as {@code get(obj, path)} does,
     * silent about misses too.
     *
     * @param path path of fields, getters, map keys and indexes
     * @since 1.2
     */
    DynView<Object> pathView(String... path);
}
