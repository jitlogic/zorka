package com.jitlogic.zorka.core.ext;

import com.jitlogic.zorka.api.AnnotatedMethod;
import com.jitlogic.zorka.api.AnnotationHandler;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProbe;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyLib;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The {@link Spy} of one Module: delegates everything, and on {@link #add} registers copies of the spy definitions:
 * for an Extension Module with every processor (top level of every stage; a {@code subchain} is covered by its outer
 * guard) wrapped in {@link GuardedProcessor}, for a built-in Module tagged with its {@link ModuleFaults} (the
 * submitter counts processor errors there, chain shapes stay unchanged). Definitions of an {@link AnnotationHandler} are
 * treated the same way, and its registration ends with the Module.
 */
final class GuardedSpy implements Spy {

    private final SpyLib spy;
    private final ModuleFaults faults;
    private final Consumer<AutoCloseable> onStop;

    GuardedSpy(SpyLib spy, ModuleFaults faults, Consumer<AutoCloseable> onStop) {
        this.spy = spy;
        this.faults = faults;
        this.onStop = onStop;
    }

    @Override
    public void add(SpyDefinition... sdefs) {
        SpyDefinition[] guarded = new SpyDefinition[sdefs.length];
        for (int i = 0; i < sdefs.length; i++) {
            guarded[i] = guard(sdefs[i]);
        }
        spy.add(guarded);
    }

    private SpyDefinition guard(SpyDefinition sdef) {
        if (!(sdef instanceof com.jitlogic.zorka.core.spy.SpyDefinition)) {
            return sdef;
        }
        com.jitlogic.zorka.core.spy.SpyDefinition core = (com.jitlogic.zorka.core.spy.SpyDefinition) sdef;
        if (faults.extension() == null) {
            return core.withFaults(faults);
        }
        return core.mapProcessors(p -> new GuardedProcessor(p, faults));
    }

    @Override
    public void onAnnotations(String annotationPackage, AnnotationHandler handler) {
        if (handler == null) {
            throw new NullPointerException("handler");
        }
        onStop.accept(spy.registerAnnotations(annotationPackage, method -> instrument(handler, method)));
    }

    private List<SpyDefinition> instrument(AnnotationHandler handler, AnnotatedMethod method) {
        if (faults.isTripped()) {
            return Collections.emptyList();
        }
        try {
            List<SpyDefinition> sdefs = handler.instrument(method);
            if (sdefs == null || sdefs.isEmpty()) {
                return Collections.emptyList();
            }
            List<SpyDefinition> guarded = new ArrayList<SpyDefinition>(sdefs.size());
            for (SpyDefinition sdef : sdefs) {
                guarded.add(guard(com.jitlogic.zorka.core.spy.SpyDefinition.forOneMethod(sdef)));
            }
            return guarded;
        } catch (Throwable e) {
            faults.error(e, "annotation handler, " + method);
            throw e;
        }
    }

    @Override
    public SpyDefinition instance(String name) {
        return spy.instance(name);
    }

    @Override
    public SpyDefinition instrument(String name) {
        return spy.instrument(name);
    }

    @Override
    public SpyMatcher byMethod(String classPattern, String methodPattern) {
        return spy.byMethod(classPattern, methodPattern);
    }

    @Override
    public SpyMatcher byMethod(int access, String classPattern, String methodPattern, String retType,
                               String... argTypes) {
        return spy.byMethod(access, classPattern, methodPattern, retType, argTypes);
    }

    @Override
    public SpyMatcher byInterfaceAndMethod(String interfacePattern, String methodPattern) {
        return spy.byInterfaceAndMethod(interfacePattern, methodPattern);
    }

    @Override
    public SpyMatcher byInterfaceAndMethod(int access, String interfacePattern, String methodPattern, String retType,
                                           String... argTypes) {
        return spy.byInterfaceAndMethod(access, interfacePattern, methodPattern, retType, argTypes);
    }

    @Override
    public SpyMatcher bySuperclassAndMethod(String superclassPattern, String methodPattern) {
        return spy.bySuperclassAndMethod(superclassPattern, methodPattern);
    }

    @Override
    public SpyMatcher bySuperclassAndMethod(int access, String superclassPattern, String methodPattern,
                                            String retType, String... argTypes) {
        return spy.bySuperclassAndMethod(access, superclassPattern, methodPattern, retType, argTypes);
    }

    @Override
    public SpyMatcher byAnyInterfaceAndMethod(String interfacePattern, String methodPattern) {
        return spy.byAnyInterfaceAndMethod(interfacePattern, methodPattern);
    }

    @Override
    public SpyMatcher byAnyInterfaceAndMethod(int access, String interfacePattern, String methodPattern,
                                              String retType, String... argTypes) {
        return spy.byAnyInterfaceAndMethod(access, interfacePattern, methodPattern, retType, argTypes);
    }

    @Override
    public SpyMatcher byClassAnnotation(String annotation, String methodPattern) {
        return spy.byClassAnnotation(annotation, methodPattern);
    }

    @Override
    public SpyMatcher byMethodAnnotation(String classPattern, String annotation) {
        return spy.byMethodAnnotation(classPattern, annotation);
    }

    @Override
    public SpyProbe fetchArg(String dst, int arg) {
        return spy.fetchArg(dst, arg);
    }

    @Override
    public SpyProbe fetchOptArg(String dst, int arg) {
        return spy.fetchOptArg(dst, arg);
    }

    @Override
    public SpyProbe fetchError(String dst) {
        return spy.fetchError(dst);
    }

    @Override
    public SpyProbe fetchRetVal(String dst) {
        return spy.fetchRetVal(dst);
    }

    @Override
    public SpyProcessor format(String dst, String expr) {
        return spy.format(dst, expr);
    }

    @Override
    public SpyProcessor get(String dst, String src, Object... path) {
        return spy.get(dst, src, path);
    }

    @Override
    public SpyProcessor put(String dst, Object val) {
        return spy.put(dst, val);
    }

    @Override
    public SpyProcessor transform(String dst, String src, String regex, String expr) {
        return spy.transform(dst, src, regex, expr);
    }

    @Override
    public SpyProcessor vcmp(String field, String op, Object value) {
        return spy.vcmp(field, op, value);
    }

    @Override
    public SpyProcessor valSetFilter(String field, Set<?> candidates) {
        return spy.valSetFilter(field, candidates);
    }

    @Override
    public SpyProcessor stringMatcher(String srcField, List<String> includes, List<String> excludes) {
        return spy.stringMatcher(srcField, includes, excludes);
    }

    @Override
    public SpyProcessor strTime(String dst) {
        return spy.strTime(dst);
    }

    @Override
    public SpyProcessor strClock(String dst, String src) {
        return spy.strClock(dst, src);
    }

    @Override
    public SpyProcessor markError() {
        return spy.markError();
    }

    @Override
    public void markError(Map<String, Object> record) {
        spy.markError(record);
    }

    @Override
    public SpyProcessor callStats(CallMetric metric, String timeField, String... labelFields) {
        return spy.callStats(metric, timeField, labelFields);
    }

    @Override
    public SpyProcessor callEnter(CallMetric metric) {
        return spy.callEnter(metric);
    }

    @Override
    public SpyProcessor trackState(GaugeSet set, String objField, String instanceField) {
        return spy.trackState(set, objField, instanceField);
    }

    @Override
    public SpyProcessor count(CounterMetric metric, String... labelFields) {
        return spy.count(metric, labelFields);
    }

    @Override
    public SpyProcessor zorkaStats(String mbsName, String beanName, String attrName, String keyExpr) {
        return spy.zorkaStats(mbsName, beanName, attrName, keyExpr);
    }

    @Override
    public SpyProcessor zorkaStats(String mbsName, String beanName, String attrName, String keyExpr, String timeField,
                                   String throughputField, int actions) {
        return spy.zorkaStats(mbsName, beanName, attrName, keyExpr, timeField, throughputField, actions);
    }

    @Override
    public SpyProcessor shelve(String shelfName, int timeout, boolean useHashCodes, String keyAttr, String... vAttrs) {
        return spy.shelve(shelfName, timeout, useHashCodes, keyAttr, vAttrs);
    }

    @Override
    public SpyProcessor unshelve(String shelfName, boolean useHashCodes, String keyAttr, String... vAttrs) {
        return spy.unshelve(shelfName, useHashCodes, keyAttr, vAttrs);
    }

    @Override
    public SpyProcessor subchain(SpyProcessor... processors) {
        return spy.subchain(processors);
    }
}
