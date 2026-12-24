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

    /** Record field read by {@link #callStats} as the {@code error.type} of a failed call. */
    String ERROR_TYPE = "ERROR_TYPE";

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

    /**
     * Creates a definition without probes and processors, while {@link #instrument(String)} measures the time of each
     * call. As it is, it makes a method traced and does nothing else.
     *
     * @param name name of the definition, shown in diagnostics
     * @return new definition
     * @since 1.2
     */
    SpyDefinition instance(String name);

    /**
     * Instruments methods by the annotations of one package: the handler gets every method of a loaded class that has
     * such annotations (on the class, a method or a parameter), with their values, and returns the definitions for it.
     * They apply after those registered with {@link #add} and are not registered themselves. Other classes are not
     * touched. The registration ends when the Module stops.
     * <p>
     * Nothing is retransformed: a class loaded before the registration gets no definitions until something else
     * retransforms it. The definitions of a class are kept while its class loader exists, so the handler is not called
     * again when the class is retransformed, nor when it is redefined with other annotations (hot swap).
     *
     * @param annotationPackage package of the annotation types, for example {@code com.example.annotations}; packages
     *                          below it count too
     * @since 1.2
     */
    void onAnnotations(String annotationPackage, AnnotationHandler handler);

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

    /**
     * Matches methods declared in classes that have a superclass, at any level ({@code java.lang.Object} excluded),
     * whose name matches. Only methods declared in the matched class are instrumented, not those of the named
     * superclass (use {@link #byMethod(String, String)} for them). Matches public methods. The hierarchy is read
     * from class bytes: matching loads no class. A superclass whose class bytes are not available ends its branch.
     *
     * @param superclassPattern class name, mask ({@code *}, {@code **}) or regular expression after {@code ~}
     * @param methodPattern     method name pattern
     */
    SpyMatcher bySuperclassAndMethod(String superclassPattern, String methodPattern);

    /**
     * As {@link #bySuperclassAndMethod(String, String)}, with access, return type and argument types as in
     * {@link #byMethod(int, String, String, String, String...)}.
     */
    SpyMatcher bySuperclassAndMethod(int access, String superclassPattern, String methodPattern, String retType,
                                     String... argTypes);

    /**
     * Matches methods declared in classes that have an interface whose name matches: declared by the class itself,
     * by any superclass or by any super-interface of those (as opposed to {@link #byInterfaceAndMethod(String,
     * String)}, which matches interfaces the class declares itself). Only methods declared in the matched class are
     * instrumented. Matches public methods. The hierarchy is read from class bytes: matching loads no class. A
     * supertype whose class bytes are not available ends its branch.
     *
     * @param interfacePattern interface name, mask ({@code *}, {@code **}) or regular expression after {@code ~}
     * @param methodPattern    method name pattern
     */
    SpyMatcher byAnyInterfaceAndMethod(String interfacePattern, String methodPattern);

    /**
     * As {@link #byAnyInterfaceAndMethod(String, String)}, with access, return type and argument types as in
     * {@link #byMethod(int, String, String, String, String...)}.
     */
    SpyMatcher byAnyInterfaceAndMethod(int access, String interfacePattern, String methodPattern, String retType,
                                       String... argTypes);

    /**
     * Matches public methods of classes that carry an annotation, by method name pattern. The annotation is the one
     * recorded in the class file of the class itself (runtime and class retention); annotations of superclasses and
     * meta-annotations are not considered, so register each annotation (for example {@code @RestController} and
     * {@code @Controller}) separately. Reading annotations loads no class, neither the annotated nor the annotation
     * one.
     *
     * @param annotation    annotation class name, or mask ({@code *}, {@code **}); no regular expressions
     * @param methodPattern method name pattern
     */
    SpyMatcher byClassAnnotation(String annotation, String methodPattern);

    /**
     * Matches methods that carry an annotation, in classes whose name matches. Takes methods of any access (public,
     * protected, package and private), but no constructors and no static initialisers. Annotation rules as in
     * {@link #byClassAnnotation(String, String)}.
     *
     * @param classPattern class name, mask or regular expression after {@code ~}
     * @param annotation   annotation class name, or mask ({@code *}, {@code **}); no regular expressions
     */
    SpyMatcher byMethodAnnotation(String classPattern, String annotation);

    // Probes

    /**
     * Fetches a method argument.
     *
     * @param dst record field to store it in
     * @param arg argument index (1 is the first argument of an instance method, 0 for a static method)
     */
    SpyProbe fetchArg(String dst, int arg);

    /**
     * Like {@link #fetchArg(String, int)}, for a definition that matches methods of different arity: an argument the
     * method does not have is {@code null}. With {@code fetchArg} such a method is left uninstrumented.
     *
     * @since 1.1
     */
    SpyProbe fetchOptArg(String dst, int arg);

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

    /**
     * Records a finished call in a call metric (use it in {@code onSubmit}). The call counts as an error when the
     * record has the error stage ({@link #markError()}); its {@code error.type} is then the value of the field
     * {@link #ERROR_TYPE}, or {@code _OTHER}. When the same Probe has {@link #callEnter}, the call also leaves the
     * in-flight count. Records whose time or label fields are missing are passed on without updating the metric;
     * the processor never throws.
     *
     * @param metric      call metric (an inert or null one makes the processor pass records through)
     * @param timeField   field holding the duration in nanoseconds (a {@code Long})
     * @param labelFields fields holding the label values, in the order of the metric's label attributes; a value is
     *                    taken with {@code toString()}, a null one leaves the label absent
     */
    SpyProcessor callStats(CallMetric metric, String timeField, String... labelFields);

    /**
     * Counts a call as in flight (use it in {@code onEnter}) for the peak number of simultaneous calls of the
     * metric; {@link #callStats} on the same Probe ends it. Optional.
     * <p>
     * Every record that {@code callEnter} marks must reach {@code callStats}: the call leaves the in-flight count
     * only there. A filter that drops a marked record before {@code callStats} (in {@code onReturn}, {@code onError},
     * or in {@code onSubmit} ahead of it, or in {@code onEnter} after {@code callEnter}) leaves the count raised for
     * good, and the peak drifts upward. Put filters before {@code callEnter} in {@code onEnter}, or after
     * {@code callStats}.
     */
    SpyProcessor callEnter(CallMetric metric);

    /**
     * Tracks the object of a record field in a gauge set (use it where the object is constructed or started). Only
     * enqueues the object: no getter is read on the application thread. A record whose object field is null or
     * missing is passed on unchanged; the processor never throws.
     *
     * @param set           gauge set (an inert or null one makes the processor pass records through)
     * @param objField      field holding the object to track
     * @param instanceField field holding the instance name (taken with {@code toString()} on the collector thread),
     *                      or null for a generated name
     */
    SpyProcessor trackState(GaugeSet set, String objField, String instanceField);

    /** Adds one to a counter per record; label fields as in {@link #callStats}. */
    SpyProcessor count(CounterMetric metric, String... labelFields);

    /** Puts record fields on a shelf, to be taken off by {@link #unshelve} in another method. */
    SpyProcessor shelve(String shelfName, int timeout, boolean useHashCodes, String keyAttr, String... vAttrs);

    /** Restores record fields from a shelf filled by {@link #shelve}. */
    SpyProcessor unshelve(String shelfName, boolean useHashCodes, String keyAttr, String... vAttrs);

    /** Runs processors in order; when one returns null the rest are skipped and the record goes on as it was. */
    SpyProcessor subchain(SpyProcessor... processors);
}
