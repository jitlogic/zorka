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

package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import org.objectweb.asm.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Traverses class file and instruments selected method according to supplied spy definitions.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class SpyClassVisitor extends ClassVisitor {

    /**
     * Logger
     */
    private final Logger log = LoggerFactory.getLogger(this.getClass());

    /**
     * Parent class transformer
     */
    private SpyClassTransformer transformer;

    /**
     * Defining class loader.
     */
    private ClassLoader classLoader;

    /**
     * List of spy definitions to be applied (visitor will only check for method matches, not class matches!)
     */
    private List<SpyDefinition> sdefs;

    /** Definitions for single methods, by name and descriptor; applied after {@link #sdefs}. */
    private List<Map<String, List<SpyDefinition>>> annotationDefinitions = Collections.emptyList();

    /**
     * List of matchers used by tracer generation code.
     */
    private Tracer tracer;

    /**
     * Name of instrumented class
     */
    private String className;

    /**
     * Interfaces declared by the class itself.
     */
    private List<String> classInterfaces;

    /**
     * Interfaces declared by the class, by any superclass and by any super-interface. Filled only if any matcher
     * applied to the class is transitive (null otherwise: matchers then use the direct list).
     */
    private List<String> allInterfaces;

    /**
     * Superclass of the class (direct), and all superclasses (only if any matcher is transitive).
     */
    private List<String> superclasses = new ArrayList<String>(1), allSuperclasses;

    /**
     * List of class annotations encountered when traversing class
     */
    private List<String> classAnnotations = new ArrayList<String>();

    private SymbolRegistry symbolRegistry;

    /**
     * True if any matcher applied to this class looks for superclasses or interfaces transitively.
     */
    private boolean transitive;

    private boolean bytecodeWasModified = false;

    /** Reader of the class being visited. */
    private ClassReader classReader;

    /** maxLocals of the original methods (keyed by name and descriptor), read on first need. */
    private Map<String, Integer> maxLocals;

    /**
     * Creates Spy class visitor.
     *
     * @param transformer parent class transformer
     * @param className   class name
     * @param sdefs       list of spy definitions to be applied
     * @param tracer      reference to tracer
     * @param cv          output class visitor (typically ClassWriter)
     */
    public SpyClassVisitor(SpyClassTransformer transformer, ClassLoader classLoader, SymbolRegistry symbolRegistry,
                           String className, List<SpyDefinition> sdefs, Tracer tracer, ClassVisitor cv) {
        super(Opcodes.ASM9, cv);
        this.transformer = transformer;
        this.classLoader = classLoader;
        this.symbolRegistry = symbolRegistry;
        this.className = className;
        this.sdefs = sdefs;
        this.tracer = tracer;

        for (SpyDefinition sdef : sdefs) {
            transitive |= hasTransitiveMatcher(sdef.getMatcherSet());
        }

        if (tracer != null) {
            transitive |= hasTransitiveMatcher(tracer.getMatcherSet());
        }
    }


    private static boolean hasTransitiveMatcher(SpyMatcherSet matcherSet) {
        for (SpyMatcher matcher : matcherSet.getMatchers()) {
            if (matcher.hasFlags(SpyMatcher.RECURSIVE)
                    && matcher.hasFlags(SpyMatcher.BY_SUPERCLASS | SpyMatcher.BY_INTERFACE)) {
                return true;
            }
        }
        return false;
    }


    @Override
    public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
        cv.visit(version, access, name, signature, superName, interfaces);

        classInterfaces = new ArrayList<String>(interfaces.length);

        for (String ifname : interfaces) {
            classInterfaces.add(ifname.replace('/', '.'));
        }

        if (superName != null) {
            superclasses.add(superName.replace('/', '.'));
        }

        if (transitive) {
            allSuperclasses = new ArrayList<String>();
            allInterfaces = new ArrayList<String>();
            // Hierarchy is read from class bytes, no class is loaded here.
            transformer.getResolver().collectSupertypes(SpyClassTransformer.effectiveLoader(classLoader),
                    superName != null ? superName.replace('/', '.') : null, classInterfaces,
                    allSuperclasses, allInterfaces);
        }
    }


    @Override
    public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
        classAnnotations.add(desc.replace("/", "."));
        return super.visitAnnotation(desc, visible);
    }


    /** Has to be set to the reader that drives this visitor before the class is visited. */
    void setClassReader(ClassReader classReader) {
        this.classReader = classReader;
    }


    /** Has to be called before the class is visited, when there are any. */
    void setAnnotationDefinitions(List<Map<String, List<SpyDefinition>>> annotationDefinitions) {
        this.annotationDefinitions = annotationDefinitions;
    }


    private static boolean hasReturnProbe(List<SpyContext> ctxs) {
        for (SpyContext ctx : ctxs) {
            if (SpyMethodVisitor.findReturnProbe(ctx) != null) {
                return true;
            }
        }
        return false;
    }


    /**
     * Returns maxLocals of an original method. The class file has it only after the method's code, while it is needed
     * before the code is instrumented, so it takes one more pass over the class. That pass runs once per class, and
     * only for classes with a method that has a return probe.
     */
    private int originalMaxLocals(String methodName, String methodDesc) {
        if (maxLocals == null) {
            final Map<String, Integer> found = new HashMap<String, Integer>();
            classReader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, final String name, final String desc,
                                                 String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitMaxs(int maxStack, int locals) {
                            found.put(name + desc, locals);
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            maxLocals = found;
        }
        // Abstract and native methods have no code, hence no entry.
        Integer ret = maxLocals.get(methodName + methodDesc);
        return ret != null ? ret : 0;
    }


    private int lastArgIndex(int access, String methodSignature) {
        return Type.getArgumentTypes(methodSignature).length + ((0 != (access & 8)) ? 0 : 1) - 1;
    }


    @Override
    public MethodVisitor visitMethod(int access, String methodName, String methodDesc,
                                     String methodSignature, String[] exceptions) {

        if (log.isTraceEnabled()) {
            log.trace("Encountered method: " + className + "." + methodName + " " + methodDesc);
        }

        MethodVisitor mv = createVisitor(access, methodName, methodDesc, methodSignature, exceptions);
        List<SpyContext> ctxs = new ArrayList<SpyContext>(sdefs.size() + 2);

        boolean m = true;

        for (SpyDefinition sdef : sdefs) {
            if (sdef.getMatcherSet().methodMatch(className, superclasses, allSuperclasses, classAnnotations,
                    classInterfaces, allInterfaces, access, methodName, methodDesc, null)) {
                addContext(ctxs, sdef, access, methodName, methodDesc);
            }

            if (sdef.getMatcherSet().hasMethodAnnotations()) {
                m = false;
            }
        }

        for (Map<String, List<SpyDefinition>> defs : annotationDefinitions) {
            for (SpyDefinition sdef : defs.getOrDefault(methodName + methodDesc,
                    Collections.<SpyDefinition>emptyList())) {
                addContext(ctxs, sdef, access, methodName, methodDesc);
            }
        }

        boolean tracerMatched = tracer.getMatcherSet().methodMatch(className, superclasses, allSuperclasses,
                classAnnotations, classInterfaces, allInterfaces, access, methodName, methodDesc, null);
        boolean traceSpyMethods = tracer.isTraceSpyMethods() && ctxs.size() > 0;

        if (ctxs.size() > 0 || tracerMatched) {
            bytecodeWasModified = true;
            // Method annotations are not known yet: SpyMethodVisitor makes the final trace decision in its prolog.
            return new SpyMethodVisitor(m, symbolRegistry, tracer.getMatcherSet(), tracerMatched, traceSpyMethods,
                    className, superclasses, allSuperclasses, classAnnotations, classInterfaces, allInterfaces,
                    access, methodName, methodDesc, ctxs,
                    hasReturnProbe(ctxs) ? originalMaxLocals(methodName, methodDesc) : 0, mv);
        }

        return mv;
    }

    private void addContext(List<SpyContext> ctxs, SpyDefinition sdef, int access, String methodName,
                            String methodDesc) {
        if (sdef.getLastArgIndex() > lastArgIndex(access, methodDesc)) {
            log.error("Cannot instrument method " + className + "." + methodName
                + "(). SpyDef " + sdef.getName() + " refers to argument(s) beyond method argument list.");
        } else {
            log.info("Instrumenting method for " + sdef.getName() + ": " + className + "." + methodName
                + " " + methodDesc);
            ctxs.add(transformer.lookup(
                new SpyContext(sdef, className, methodName, methodDesc, access)));
        }
    }

    /**
     * Creates method visitor for given method.
     *
     * @param access     method access flags
     * @param name       method name
     * @param desc       method descriptor
     * @param signature  method signature
     * @param exceptions names of thrown exceptions
     * @return method visitor
     */
    protected MethodVisitor createVisitor(int access, String name, String desc, String signature, String[] exceptions) {
        return cv.visitMethod(access, name, desc, signature, exceptions);
    }

    public boolean wasBytecodeModified() {
        return bytecodeWasModified;
    }
}
