/*
 * Copyright (c) 2012-2020 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.core.spy.CachedClassInfo;
import com.jitlogic.zorka.core.spy.PatternMatcherSet;
import com.jitlogic.zorka.core.spy.SpyClassResolver;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.core.spy.SpyLib;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import org.slf4j.impl.ZorkaTrapperLogger;
import com.jitlogic.zorka.core.test.spy.support.hierarchy.CountingClassLoader;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Set;
import java.util.TreeSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Hierarchy, any-interface and annotation matchers: matching reads class bytes and never loads classes.
 */
public class HierarchyMatchersUnitTest extends BytecodeInstrumentationFixture {

    private static final String P = CountingClassLoader.FIXTURE_PKG;

    private final CountingClassLoader loader = new CountingClassLoader(getClass().getClassLoader(), "Missing");

    private static final List<String> NONE = Collections.emptyList();

    private final SpyClassResolver resolver = new SpyClassResolver(new MethodCallStatistics());

    // Resolver: hierarchy from bytes

    @Test
    public void testResolverCollectsTransitiveSuperclassesAndInterfaces() {
        List<String> supers = new ArrayList<String>(), ifcs = new ArrayList<String>();

        resolver.collectSupertypes(loader, P + "B", NONE, supers, ifcs);

        assertEquals(Arrays.asList(P + "B", P + "A"), supers);
        assertTrue(ifcs.toString(), ifcs.containsAll(Arrays.asList(P + "I1", P + "I2")));
        assertEquals(2, ifcs.size());
        assertEquals("Resolver must not load classes", 0, loader.loadCount());
        assertFalse(loader.isLoaded(P + "A"));
    }

    @Test
    public void testResolverEndsBranchAtMissingSupertype() {
        List<String> supers = new ArrayList<String>(), ifcs = new ArrayList<String>();

        resolver.collectSupertypes(loader, P + "Missing", NONE, supers, ifcs);

        assertEquals("Missing type itself is known from its subtype", Arrays.asList(P + "Missing"), supers);
        assertTrue("Nothing is known above a missing type: " + ifcs, ifcs.isEmpty());
        assertEquals(0, loader.loadCount());
    }

    @Test
    public void testResolverExcludesObjectAndSurvivesDirectInterfaceOnly() {
        List<String> supers = new ArrayList<String>(), ifcs = new ArrayList<String>();

        resolver.collectSupertypes(loader, "java.lang.Object", Arrays.asList(P + "I2"), supers, ifcs);

        assertTrue(supers.toString(), supers.isEmpty());
        assertEquals(2, ifcs.size());
    }

    @Test
    public void testResolverReadsAnnotationsFromBytes() {
        CachedClassInfo ci = resolver.getBytecodeInfo(loader, P + "RtAnnotated");

        assertNotNull(ci);
        assertEquals(Arrays.asList("L" + P + "RtAnn;"), Arrays.asList(ci.getClassAnnotations()));
        assertEquals(0, ci.getMethodAnnotations().length);
        assertEquals(0, loader.loadCount());
        assertFalse(loader.isLoaded(P + "RtAnn"));

        CachedClassInfo mi = resolver.getBytecodeInfo(loader, P + "MethodAnnotated");
        assertEquals(Arrays.asList("L" + P + "MAnn;"), Arrays.asList(mi.getMethodAnnotations()));
    }

    @Test
    public void testResolverReturnsNullForMissingBytesWithoutLoading() {
        assertNull(resolver.getBytecodeInfo(loader, P + "Missing"));
        assertEquals(0, loader.loadCount());
    }

    // Transformation: which methods of a class end up calling MainSubmitter

    /**
     * Transforms a fixture class through the counting loader (bytes only: nothing is defined) and returns names of
     * methods that call {@code MainSubmitter.submit}, that is, were instrumented by a spy definition (trace calls
     * of the tracer, which also hit methods of a class a definition cannot decide on, are not counted).
     */
    private Set<String> instrumented(String simpleName) throws Exception {
        return callers(simpleName, "submit");
    }

    /** Names of methods of a transformed fixture class that call {@code MainSubmitter.<callee>}. */
    private Set<String> callers(String simpleName, final String callee) throws Exception {
        String internalName = (P + simpleName).replace('.', '/');
        byte[] out = engine.transform(loader, internalName, null, null, loader.bytesOf(P + simpleName));
        final Set<String> methods = new TreeSet<String>();

        if (out != null) {
            new ClassReader(out).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, final String name, String desc, String sig, String[] exs) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMethodInsn(int opcode, String owner, String mn, String d, boolean itf) {
                            if ("com/jitlogic/zorka/core/spy/MainSubmitter".equals(owner) && callee.equals(mn)) {
                                methods.add(name);
                            }
                        }
                    };
                }
            }, 0);
        }

        assertEquals("Matching must not load any class", 0, loader.loadCount());

        return methods;
    }

    private Set<String> traced(String simpleName) throws Exception {
        return callers(simpleName, "traceEnter");
    }

    private static Set<String> set(String... names) {
        return new TreeSet<String>(Arrays.asList(names));
    }

    @Test
    public void testSuperclassMatcherReachesAllLevelsBelowButNotNamedClass() throws Exception {
        engine.add(spy.instrument("x").include(spy.bySuperclassAndMethod(P + "A", "m")));

        assertEquals(set("m"), instrumented("C"));
        assertEquals(set("m"), instrumented("B"));
        assertEquals("A has no superclass A", set(), instrumented("A"));
        assertEquals(set(), instrumented("Unrelated"));
    }

    @Test
    public void testSuperclassMatcherByAccessAndSignature() throws Exception {
        engine.add(spy.instrument("x").include(
                spy.bySuperclassAndMethod(SpyLib.AC_PUBLIC, P + "A", "m", "void", SpyLib.SM_NOARGS)));

        assertEquals(set("m"), instrumented("C"));
    }

    @Test
    public void testAnyInterfaceMatcherReachesInterfaceThroughSuperclassAndSuperInterface() throws Exception {
        engine.add(spy.instrument("x").include(spy.byAnyInterfaceAndMethod(P + "I1", "x")));

        assertEquals("C -> B -> A -> I2 -> I1", set("x"), instrumented("C"));
        assertEquals("A declares I2, which extends I1", set("x"), instrumented("A"));
        assertEquals("B declares no x", set(), instrumented("B"));
        assertEquals(set(), instrumented("Unrelated"));
    }

    @Test
    public void testAnyInterfaceMatcherByAccessAndSignature() throws Exception {
        engine.add(spy.instrument("x").include(
                spy.byAnyInterfaceAndMethod(SpyLib.AC_PUBLIC, P + "I1", "x", "void", SpyLib.SM_NOARGS)));

        assertEquals(set("x"), instrumented("C"));
    }

    @Test
    public void testDirectInterfaceMatcherDoesNotReachTransitiveInterface() throws Exception {
        engine.add(spy.instrument("x").include(spy.byInterfaceAndMethod(P + "I1", "x")));

        assertEquals(set(), instrumented("C"));
        assertEquals("A declares I2 only", set(), instrumented("A"));
    }

    @Test
    public void testDirectInterfaceMatcherStaysDirectNextToTransitiveMatcherOfAnotherDefinition() throws Exception {
        engine.add(spy.instrument("direct").include(spy.byInterfaceAndMethod(P + "I1", "x")));
        engine.add(spy.instrument("transitive").include(spy.byAnyInterfaceAndMethod(P + "I1", "m")));

        assertEquals("only the transitive definition instruments C", set("m"), instrumented("C"));
    }

    @Test
    public void testNoClassIsLoadedWhateverIsMatched() throws Exception {
        engine.add(spy.instrument("a").include(spy.bySuperclassAndMethod(P + "A", "*")));
        engine.add(spy.instrument("b").include(spy.byAnyInterfaceAndMethod(P + "I1", "*")));
        engine.add(spy.instrument("c").include(spy.byClassAnnotation(P + "RtAnn", "*")));
        engine.add(spy.instrument("d").include(spy.byMethodAnnotation(P + "**", P + "MAnn")));

        for (String c : new String[]{"A", "B", "C", "D", "RtAnnotated", "RtAnnotatedSub", "ClAnnotated", "MetaOnly",
                "MethodAnnotated", "Unrelated", "I1", "I2"}) {
            instrumented(c);
        }

        assertEquals(0, loader.loadCount());
    }

    // Missing supertype bytes

    private List<String> errors = new ArrayList<String>();

    private ZorkaTrapper captureErrors() {
        ZorkaTrapper previous = ZorkaLoggerFactory.getInstance().swapTrapper(new ZorkaTrapper() {
            @Override
            public void trap(ZorkaLogLevel level, String tag, String msg, Throwable e, Object... args) {
                if (level == ZorkaLogLevel.ERROR) {
                    errors.add(tag + ": " + ZorkaTrapperLogger.format(msg, args != null ? args : new Object[0]));
                }
            }
        });
        errors.clear(); // the swap replays the lines the old trapper held, those of earlier tests included
        return previous;
    }

    @Test
    public void testMissingSuperclassIsNotAnError() throws Exception {
        engine.add(spy.instrument("direct").include(spy.byMethod(P + "D", "other")));
        engine.add(spy.instrument("super").include(spy.bySuperclassAndMethod(P + "A", "m")));
        engine.add(spy.instrument("ifc").include(spy.byAnyInterfaceAndMethod(P + "I1", "m")));

        ZorkaTrapper previous = captureErrors();
        try {
            Set<String> ims = instrumented("D");
            assertEquals("byMethod still applies, nothing matches through Missing", set("other"), ims);
        } finally {
            ZorkaLoggerFactory.getInstance().swapTrapper(previous);
        }

        assertTrue("no ERROR expected: " + errors, errors.isEmpty());
    }

    @Test
    public void testSuperclassMatcherNamingMissingClassStillMatches() throws Exception {
        engine.add(spy.instrument("super").include(spy.bySuperclassAndMethod(P + "Missing", "m")));

        assertEquals("the name of Missing is known from D itself", set("m"), instrumented("D"));
    }

    // Annotations

    @Test
    public void testClassAnnotationMatcherForRuntimeRetention() throws Exception {
        engine.add(spy.instrument("x").include(spy.byClassAnnotation(P + "RtAnn", "m*")));

        assertEquals("only public methods whose name matches", set("m1"), instrumented("RtAnnotated"));
        assertEquals("annotation is not inherited from a superclass", set(), instrumented("RtAnnotatedSub"));
        assertEquals("meta-annotated only", set(), instrumented("MetaOnly"));
    }

    @Test
    public void testClassAnnotationMatcherForClassRetention() throws Exception {
        engine.add(spy.instrument("x").include(spy.byClassAnnotation(P + "ClAnn", "m*")));

        assertEquals(set("m1"), instrumented("ClAnnotated"));
        assertEquals(set(), instrumented("RtAnnotated"));
    }

    @Test
    public void testMethodAnnotationMatcherTakesMethodsOfAnyAccessButNoConstructors() throws Exception {
        engine.add(spy.instrument("x").include(spy.byMethodAnnotation(P + "Method*", P + "MAnn")));

        assertEquals(set("pubM", "protM", "pkgM", "privM"), instrumented("MethodAnnotated"));
    }

    @Test
    public void testMethodAnnotationMatcherTracesOnlyAnnotatedMethods() throws Exception {
        engine.add(spy.instrument("x").include(spy.byMethodAnnotation(P + "Method*", P + "MAnn")));

        assertEquals("class-level decision must not trace unannotated methods",
                set("pubM", "protM", "pkgM", "privM"), traced("MethodAnnotated"));
    }

    @Test
    public void testTracerAnyInterfaceMatcherIsTransitive() throws Exception {
        agentInstance.getTracer().include(spy.byAnyInterfaceAndMethod(P + "I1", "x"));
        agentInstance.getTracer().setTraceSpyMethods(false);

        assertEquals(set("x"), traced("C"));
        assertEquals(set(), traced("B"));
    }

    @Test
    public void testTracerInterfaceMatcherStaysDirect() throws Exception {
        agentInstance.getTracer().include(spy.byInterfaceAndMethod(P + "I1", "x"));
        agentInstance.getTracer().setTraceSpyMethods(false);

        assertEquals("C reaches I1 only through A and I2", set(), traced("C"));
    }

    // Retransform selection: classMatch(Class, boolean) over loaded classes

    private Class<?> load(String simpleName) throws Exception {
        return loader.loadClass(P + simpleName);
    }

    private PatternMatcherSet set(SpyMatcher matcher) {
        return new PatternMatcherSet(matcher);
    }

    @Test
    public void testRetransformSelectsSubclassesOfSuperclassMatcherOnly() throws Exception {
        Class<?> c = load("C"), b = load("B"), a = load("A"), unrelated = load("Unrelated");
        PatternMatcherSet pms = set(spy.bySuperclassAndMethod(P + "A", "m"));

        int before = loader.loadCount();

        assertTrue(pms.classMatch(c, false));
        assertTrue(pms.classMatch(b, false));
        assertFalse("A has no superclass A", pms.classMatch(a, false));
        assertFalse(pms.classMatch(unrelated, false));

        assertEquals(before, loader.loadCount());
    }

    @Test
    public void testRetransformDirectSuperclassMatcherSelectsDirectSubclassesOnly() throws Exception {
        PatternMatcherSet pms = set(new SpyMatcher(SpyMatcher.BY_SUPERCLASS | SpyMatcher.BY_METHOD_NAME, 1,
                P + "A", "m", null));
        Class<?> c = load("C"), b = load("B");

        assertTrue(pms.classMatch(b, false));
        assertFalse(pms.classMatch(c, false));
    }

    @Test
    public void testRetransformSelectsClassesWithAnyInterfaceMatcher() throws Exception {
        Class<?> c = load("C"), unrelated = load("Unrelated");
        PatternMatcherSet pms = set(spy.byAnyInterfaceAndMethod(P + "I1", "x"));

        int before = loader.loadCount();

        assertTrue(pms.classMatch(c, false));
        assertFalse(pms.classMatch(unrelated, false));

        assertEquals(before, loader.loadCount());
    }

    @Test
    public void testRetransformSelectsByClassAnnotationFromBytes() throws Exception {
        Class<?> rt = load("RtAnnotated"), sub = load("RtAnnotatedSub"), cl = load("ClAnnotated"),
                meta = load("MetaOnly"), unrelated = load("Unrelated");
        PatternMatcherSet byRt = set(spy.byClassAnnotation(P + "RtAnn", "m*"));
        PatternMatcherSet byCl = set(spy.byClassAnnotation(P + "ClAnn", "m*"));

        int before = loader.loadCount();

        assertTrue(byRt.classMatch(rt, false));
        assertFalse("@Inherited is reflection only: not inherited from class bytes", byRt.classMatch(sub, false));
        assertFalse(byRt.classMatch(meta, false));
        assertFalse(byRt.classMatch(unrelated, false));
        assertTrue("class retention is not visible to reflection, only in bytes", byCl.classMatch(cl, false));
        assertFalse(byCl.classMatch(rt, false));

        assertEquals("selection must not load classes", before, loader.loadCount());
        assertFalse(loader.isLoaded(P + "RtAnn"));
        assertFalse(loader.isLoaded(P + "ClAnn"));
        assertFalse(loader.isLoaded(P + "MetaAnn"));
    }

    @Test
    public void testRetransformSelectsByMethodAnnotationFromBytes() throws Exception {
        Class<?> annotated = load("MethodAnnotated"), unrelated = load("Unrelated");
        PatternMatcherSet pms = set(spy.byMethodAnnotation(P + "**", P + "MAnn"));

        int before = loader.loadCount();

        assertTrue(pms.classMatch(annotated, false));
        assertFalse(pms.classMatch(unrelated, false));

        assertEquals(before, loader.loadCount());
        assertFalse(loader.isLoaded(P + "MAnn"));
    }

    @Test
    public void testRetransformWithUnreadableBytesSelectsByNameOnly() throws Exception {
        CountingClassLoader blind = new CountingClassLoader(getClass().getClassLoader()).hideBytesOf("MethodAnnotated", "RtAnnotated");
        Class<?> mannotated = blind.loadClass(P + "MethodAnnotated"), rt = blind.loadClass(P + "RtAnnotated");

        assertTrue("name part matches", set(spy.byMethodAnnotation(P + "Method*", P + "MAnn")).classMatch(mannotated, false));
        assertFalse("annotation part cannot be read", set(spy.byClassAnnotation(P + "RtAnn", "m*")).classMatch(rt, false));
    }
}
