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

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Spy instrumentation DSL: builds {@link SpyDefinition}s from matchers, probes and processors.
 *
 * <p>A typical use, inside a Module constructor:</p>
 * <pre>
 * Spy spy = ctx.spy();
 * spy.add(spy.instrument("MY_HANDLER")
 *     .onEnter(spy.fetchArg("REQ", 1), (SpyProcessor) rec -&gt; rec)
 *     .include(spy.byMethod("com.example.Handler", "handle")));
 * </pre>
 *
 * <p>Processors are {@link SpyProcessor}s, so a lambda can stand wherever one is taken.</p>
 */
public interface Spy {

    /** Stage of a method: entry. */
    int ON_ENTER = 0;
    /** Stage of a method: normal return. */
    int ON_RETURN = 1;
    /** Stage of a method: exit with an exception. */
    int ON_ERROR = 2;
    /** Stage: record submission. */
    int ON_SUBMIT = 3;

    /** {@link #zorkaStats} action: update call statistics. */
    int ACTION_STATS = 0x01;
    /** {@link #zorkaStats} action: count method entry. */
    int ACTION_ENTER = 0x02;
    /** {@link #zorkaStats} action: count method exit. */
    int ACTION_EXIT = 0x04;

    /** Access flag: public methods. */
    int AC_PUBLIC = 0x000001;
    /** Access flag: protected methods. */
    int AC_PROTECTED = 0x000004;

    /** Method signature marker: a method without arguments. */
    String SM_NOARGS = "<no-args>";

    /**
     * Registers definitions with the instrumentation engine. Only registered definitions instrument classes.
     *
     * @param sdefs definitions created by {@link #instrument(String)}
     */
    void add(SpyDefinition... sdefs);

    /**
     * Creates an empty definition.
     *
     * @param name name of the definition, shown in diagnostics
     * @return new definition
     */
    SpyDefinition instrument(String name);

    // Matchers

    /**
     * Matches methods by class and method name patterns (exact names, masks, or regular expressions after
     * {@code ~}).
     */
    SpyMatcher byMethod(String classPattern, String methodPattern);

    /**
     * Matches methods by access, class and method patterns, return type and argument types.
     *
     * @param access     access flags (for example {@link #AC_PUBLIC})
     * @param retType    return type pattern
     * @param argTypes   argument type patterns, or {@link #SM_NOARGS}
     */
    SpyMatcher byMethod(int access, String classPattern, String methodPattern, String retType, String... argTypes);

    /** Matches methods of classes implementing an interface, by interface and method name patterns. */
    SpyMatcher byInterfaceAndMethod(String interfacePattern, String methodPattern);

    /** As {@link #byMethod(int, String, String, String, String...)}, for classes implementing an interface. */
    SpyMatcher byInterfaceAndMethod(int access, String interfacePattern, String methodPattern, String retType,
                                    String... argTypes);

    // Probes

    /**
     * Fetches a method argument.
     *
     * @param dst record field to store it in
     * @param arg argument index (1 is the first argument of an instance method, 0 for a static method)
     */
    SpyProbe fetchArg(String dst, int arg);

    /** Fetches the exception thrown by a method (in {@link #ON_ERROR}). */
    SpyProbe fetchError(String dst);

    /** Fetches the value returned by a method (in {@link #ON_RETURN}). */
    SpyProbe fetchRetVal(String dst);

    // Processors

    /** Stores a formatted string in {@code dst}; {@code ${field}} in {@code expr} references record fields. */
    SpyProcessor format(String dst, String expr);

    /** Stores the value reached from a record field through a path (fields, keys, indexes, getters). */
    SpyProcessor get(String dst, String src, Object... path);

    /** Stores a constant value in a field. */
    SpyProcessor put(String dst, Object val);

    /** Matches field {@code src} with {@code regex} and stores the template {@code expr} in {@code dst}; no match leaves the record unchanged. */
    SpyProcessor transform(String dst, String src, String regex, String expr);

    /** Passes only records where {@code (field op value)} is true; {@code op} is one of {@code > >= == <= < !=}. */
    SpyProcessor vcmp(String field, String op, Object value);

    /** Passes only records where the field value is one of the candidates. */
    SpyProcessor valSetFilter(String field, Set<?> candidates);

    /** Passes only records where the field matches the includes and none of the excludes ({@code ~} = regex). */
    SpyProcessor stringMatcher(String srcField, List<String> includes, List<String> excludes);

    /** Formats the nanosecond time field {@code T} as a human readable duration in {@code dst}. */
    SpyProcessor strTime(String dst);

    /** Formats the clock value (a {@code Long}) of field {@code src} as a time string in {@code dst}. */
    SpyProcessor strClock(String dst, String src);

    /** Marks the record as an error: the method is treated as if it had thrown. */
    SpyProcessor markError();

    /** Marks the record as an error; the call form of {@link #markError()} for processors of your own. */
    void markError(Map<String, Object> record);

    /**
     * Updates method call statistics (Zorka stats) kept under an MBean attribute.
     *
     * @param mbsName  MBean server name
     * @param beanName MBean name
     * @param attrName attribute name
     * @param keyExpr  expression of the statistic key
     */
    SpyProcessor zorkaStats(String mbsName, String beanName, String attrName, String keyExpr);

    /**
     * As {@link #zorkaStats(String, String, String, String)}, with the field holding the execution time, the
     * field holding a throughput value (or null), and the actions to perform ({@link #ACTION_STATS},
     * {@link #ACTION_ENTER}, {@link #ACTION_EXIT}, combined with {@code |}).
     */
    SpyProcessor zorkaStats(String mbsName, String beanName, String attrName, String keyExpr, String timeField,
                            String throughputField, int actions);

    /** Puts record fields on a shelf, to be taken off by {@link #unshelve} in another method. */
    SpyProcessor shelve(String shelfName, int timeout, boolean useHashCodes, String keyAttr, String... vAttrs);

    /** Restores record fields from a shelf filled by {@link #shelve}. */
    SpyProcessor unshelve(String shelfName, boolean useHashCodes, String keyAttr, String... vAttrs);

    /** Runs processors in order; when one returns null the rest are skipped and the record goes on as it was. */
    SpyProcessor subchain(SpyProcessor... processors);
}
