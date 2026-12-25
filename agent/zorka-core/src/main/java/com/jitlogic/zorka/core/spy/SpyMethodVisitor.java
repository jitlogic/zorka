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

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.core.spy.tuner.ZtxMatcherSet;
import org.objectweb.asm.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

import static org.objectweb.asm.Opcodes.*;
import static com.jitlogic.zorka.core.spy.SpyLib.*;
import static java.lang.Math.max;

/**
 * Spy method visitor is responsible for actual instrumenting. It is instantiated when Spy engine finds method that
 * has to be instrumented and inserts all probes required by passed spy contexts. If some spy contexts use method
 * attribute matches to identify methods to be instrumented, spy method visitor will look for method annotatinos and
 * decide whether method actually has to be instrumented or not.
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class SpyMethodVisitor extends MethodVisitor {

    private static final Logger log = LoggerFactory.getLogger(SpyMethodVisitor.class);

    /**
     * Class that receives data from probes
     */
    private static final String SUBMIT_CLASS = "com/jitlogic/zorka/core/spy/MainSubmitter";

    /**
     * Method used by various probes
     */
    private static final String SUBMIT_METHOD = "submit";
    private static final String SUBMIT_SIGNATURE = "(III[Ljava/lang/Object;)V";
    private static final String ENTER_METHOD = "traceEnter";
    private static final String ENTER_SIGNATURE = "(I)V";
    private static final String RETURN_METHOD = "traceReturn";
    private static final String RETURN_SIGNATURE = "()V";
    private static final String ERROR_METHOD = "traceError";
    private static final String ERROR_SIGNATURE = "(Ljava/lang/Throwable;)V";

    private static final String ENTER_S_METHOD = "traceEnterS";
    private static final String ENTER_S_SIGNATURE = "(I)V";
    private static final String RETURN_S_METHOD = "traceReturnS";
    private static final String ERROR_S_METHOD = "traceErrorS";

    /**
     * Access flags of (instrumented) method
     */
    private final int access;

    private final String className;

    private final List<String> superclasses, allSuperclasses;

    /**
     * Name of (instrumented) metod
     */
    private final String methodName;

    private final String methodSignature;

    /**
     * Argument types of (instrumented) method
     */
    private final Type[] argTypes;

    /**
     * Return type of (instrumented) method
     */
    private final Type returnType;

    /**
     * Local variable slot retaining return values (or exception objects): the first one above all locals of the
     * original method, which the method's own code (exception handlers included) never reads or writes.
     * Used only if there is a return probe.
     */
    private int retValProbeSlot;

    /**
     * Return probe (error probe) found in any of supplied contexts. It is actually only needed to
     * mark if return/error value is actually neede and generate parts of error/return fetch code that
     * has to be executed before other probes on return/error paths.
     */
    private SpyProbe returnProbe;

    /**
     * List of Spy Contexts that will receive events on this method execution. Spy contexts contain spy
     * definitions that in turn contain lists of probe definitions.
     */
    private List<SpyContext> ctxs;

    /**
     * How many elements have to be added to JVM stack by instrumented code. Used in visitMaxs() method.
     */
    private int stackDelta;

    /**
     * Label used for enclosing method code into try..finally block to intercept thrown exceptions.
     */
    private final Label lTryFrom = new Label();

    /**
     * Label used for enclosing method code into try..finally block to intercept thrown exceptions.
     */
    private final Label lTryTo = new Label();

    /**
     * Label used for enclosing method code into try..finally block to intercept thrown exceptions.
     */
    private final Label lTryHandler = new Label();

    /**
     * Boolean flag used when method annotation matching is required
     */
    private boolean matches = false;

    /**
     * Symbol registry for trace calls (null: tracing is not available for this method).
     */
    private SymbolRegistry symbolRegistry;

    /** Told of every traced method whether it stays traced for a Probe. */
    private final ZtxMatcherSet tracerMatcherSet;

    /**
     * True if the tracer matcher set matched this method.
     */
    private final boolean tracerMatched;

    /**
     * True if spy-instrumented methods are traced (tracer option) and some context was found for this method.
     */
    private final boolean traceSpyMethods;

    /**
     * Final decision, made in prolog once method annotations are known: tracer code is injected.
     */
    private boolean tracing = false;

    private List<String> annotations = new ArrayList<String>();

    private List<String> classAnnotations;

    private List<String> classInterfaces, allInterfaces;

    private List<Boolean> ctxMatches = new ArrayList<Boolean>();

    private int spyProbesEmitted = 0, tracerProbesEmitted = 0;

    private boolean prologEmitted = false;

    /**
     * Objects created by {@code new} in a constructor's arguments of {@code this(…)}/{@code super(…)}, not yet
     * initialized.
     */
    private int pendingNew = 0;

    private boolean streamingTracer = false;

    private int nProbes = 0;

    /**
     * Standard constructor.
     *
     * @param matches         true if visitor should always instrument or false if it should check for annotations
     * @param access          method access flags
     * @param methodName      method name
     * @param methodSignature method descriptor
     * @param ctxs            spy contexts interested in receiving data from this visitor
     * @param origMaxLocals   maxLocals of the original method; only used if any context has a return probe
     * @param mv              method visitor (next in processing chain)
     * @param tracerMatcherSet matcher set of the tracer
     * @param tracerMatched   tracer matcher set matched this method (decided without method annotations)
     * @param traceSpyMethods spy-instrumented methods are traced: trace if any context matches once annotations
     *                        are known
     */
    public SpyMethodVisitor(boolean matches, SymbolRegistry symbolRegistry, ZtxMatcherSet tracerMatcherSet,
                            boolean tracerMatched, boolean traceSpyMethods, String className,
                            List<String> superclasses, List<String> allSuperclasses,
                            List<String> classAnnotations, List<String> classInterfaces, List<String> allInterfaces,
                            int access, String methodName, String methodSignature,
                            List<SpyContext> ctxs, int origMaxLocals, MethodVisitor mv) {
        super(Opcodes.ASM9, mv);
        this.matches = matches;
        this.symbolRegistry = symbolRegistry;
        this.tracerMatcherSet = tracerMatcherSet;
        this.tracerMatched = tracerMatched;
        this.traceSpyMethods = traceSpyMethods;
        this.className = className;
        this.superclasses = superclasses;
        this.allSuperclasses = allSuperclasses;
        this.classAnnotations = classAnnotations;
        this.classInterfaces = classInterfaces;
        this.allInterfaces = allInterfaces;
        this.access = access;
        this.methodName = methodName;
        this.methodSignature = methodSignature;
        this.ctxs = ctxs;
        this.streamingTracer = MainSubmitter.isStreamingTracer();

        argTypes = Type.getArgumentTypes(methodSignature);
        returnType = Type.getReturnType(methodSignature);

        checkReturnVals(origMaxLocals);

        for (SpyContext ctx : ctxs) {
            List<SpyProbe> ep = ctx.getSpyDefinition().getProbes(ON_ENTER);
            List<SpyProbe> rp = ctx.getSpyDefinition().getProbes(ON_RETURN);
            List<SpyProbe> xp = ctx.getSpyDefinition().getProbes(ON_ERROR);
            nProbes += (ep != null ? ep.size() : 0) + (rp != null ? rp.size() : 0) + (xp != null ? xp.size() : 0);
        }
    }


    /**
     * Returns method name
     *
     * @return method name
     */
    public String getMethodName() {
        return methodName;
    }


    public String getClassName() {
        return className;
    }

    /**
     * Returns slot number in method stack that will retain return value (or thrown exception)
     *
     * @return slot number with return value (thrown exception)
     */
    public int getRetValProbeSlot() {
        return retValProbeSlot;
    }

    /**
     * Returns method access flags
     *
     * @return access flags of instrumented method
     */
    public int getAccess() {
        return access;
    }

    /**
     * Returns type of method argument at given position.
     *
     * @param idx argument index
     * @return argument type
     */
    public Type getArgType(int idx) {
        return argTypes[idx];
    }

    /**
     * Returns number of method arguments (not counting this).
     */
    public int getArgCount() {
        return argTypes.length;
    }

    @Override
    public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
        annotations.add(desc.replace("/", "."));
        return super.visitAnnotation(desc, visible);
    }


    @Override
    public void visitCode() {
        mv.visitCode();

        if (!"<init>".equals(methodName)) {
            emitProlog();
        }
    }

    private void emitProlog() {
        for (SpyContext ctx : ctxs) {
            PatternMatcherSet sms = ctx.getSpyDefinition().getMatcherSet();
            ctxMatches.add((!sms.hasMethodAnnotations()) ||
                    sms.methodMatch(className, superclasses, allSuperclasses, classAnnotations,
                    classInterfaces, allInterfaces, access, methodName, methodSignature, annotations));
        }


        boolean anyCtxMatches = false;
        for (boolean ctxMatch : ctxMatches) {
            anyCtxMatches |= ctxMatch;
        }

        boolean probeTraced = traceSpyMethods && anyCtxMatches;
        tracing = symbolRegistry != null && (tracerMatched || probeTraced);

        // Emit trace probe if required
        if (tracing) {
            log.debug("Will trace method: {}.{}", className, methodName);
            stackDelta = max(stackDelta, emitTraceEnter(
                    symbolRegistry.symbolId(className),
                    symbolRegistry.symbolId(methodName),
                    symbolRegistry.symbolId(methodSignature),
                    probeTraced));
        }


        // Emit ON_ENTER probes here
        for (int i = 0; i < ctxs.size(); i++) {
            if (!ctxMatches.get(i)) {
                continue;
            }
            SpyContext ctx = ctxs.get(i);
            SpyDefinition sdef = ctx.getSpyDefinition();
            if (!sdef.getProbes(ON_ENTER).isEmpty() || !sdef.getProcessors(ON_ENTER).isEmpty()
                    || sdef.getGuardId() != 0) {
                stackDelta = max(stackDelta, emitProbes(ON_ENTER, ctx));
            }
        }

        mv.visitLabel(lTryFrom);

        prologEmitted = true;
    }


    @Override
    public void visitInsn(int opcode) {
        if (opcode >= IRETURN && opcode <= RETURN) {

            // Emit ON_RETURN probes here
            if (returnProbe != null) {
                returnProbe.emitFetchRetVal(this, returnType);
            }

            emitProbes(ON_RETURN);

            // Emit trace probe at the end
            if (tracing) {
                stackDelta = max(stackDelta, emitTraceReturn());
            }
        }

        mv.visitInsn(opcode);
    }

    private void emitProbes(int stage) {
        for (int i = ctxs.size() - 1; i >= 0; i--) {
            if (!ctxMatches.get(i)) {
                continue;
            }
            SpyContext ctx = ctxs.get(i);
            SpyDefinition sdef = ctx.getSpyDefinition();
            if (getSubmitFlags(ctx.getSpyDefinition(), ON_ENTER) == SF_NONE ||
                    !sdef.getProbes(stage).isEmpty() || !sdef.getProcessors(stage).isEmpty()) {
                stackDelta = max(stackDelta, emitProbes(stage, ctx));
            }
        }
    }

    @Override
    public void visitTypeInsn(int opcode, String type) {
        super.visitTypeInsn(opcode, type);
        if (opcode == Opcodes.NEW && !prologEmitted) {
            pendingNew++;
        }
    }

    public void visitMethodInsn(int opcode, String owner, String name, String descriptor) {
        super.visitMethodInsn(opcode, owner, name, descriptor);
        checkPrologAfter(opcode, name);
    }

    public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        checkPrologAfter(opcode, name);
    }

    /**
     * A constructor's prolog goes right after its {@code this(…)}/{@code super(…)} call: the first {@code <init>}
     * call not initializing an object that a {@code new} in the call's arguments created.
     */
    private void checkPrologAfter(int opcode, String name) {
        if (opcode != Opcodes.INVOKESPECIAL || prologEmitted) {
            return;
        }
        if ("<init>".equals(name) && pendingNew > 0) {
            pendingNew--;
            return;
        }
        emitProlog();
    }

    @Override
    public void visitMaxs(int maxStack, int maxLocals) {

        mv.visitLabel(lTryTo);
        mv.visitLabel(lTryHandler);

        // Emit return value fetch code (used lated by spy probes)
        if (returnProbe != null) {
            returnProbe.emitFetchRetVal(this, Type.getType(Object.class));
        }

        // Emit spy error probes here
        emitProbes(ON_ERROR);

        // Emit trace probe at the end
        if (tracing) {
            stackDelta = max(stackDelta, emitTraceError());
        }

        mv.visitInsn(ATHROW);
        mv.visitTryCatchBlock(lTryFrom, lTryTo, lTryHandler, null);

        mv.visitMaxs(maxStack + stackDelta + nProbes,
                returnProbe != null ? max(maxLocals, retValProbeSlot + 1) : maxLocals);

        if (spyProbesEmitted > 0 || tracerProbesEmitted > 0) {
            AgentDiagnostics.inc(AgentDiagnostics.METHODS_INSTRUMENTED);
        }
    }


    /**
     * Returns flag that will be passed by probes of a given sdef on a given stage.
     * This flag is used by submit dispatcher to determine if submit record has to be
     * processed immediately or needs to wait for more data to come.
     * <p/>
     * TODO this is propably useless as submitter has reference to spy context, so can determine it by itself
     * <p/>
     * A definition with a re-entry guard always needs both its entry and its exit, as if it had work in both.
     *
     * @param sdef  spy definition
     * @param stage whether it is method entry, return or error handling
     * @return
     */
    public static int getSubmitFlags(SpyDefinition sdef, int stage) {

        boolean guarded = sdef.getGuardId() != 0;

        if (stage == ON_ENTER) {
            return (!guarded
                    && sdef.getProbes(ON_RETURN).isEmpty()
                    && sdef.getProcessors(ON_RETURN).isEmpty()
                    && sdef.getProbes(ON_ERROR).isEmpty()
                    && sdef.getProcessors(ON_ERROR).isEmpty())
                    ? SF_IMMEDIATE : SF_NONE;
        } else {
            return (!guarded
                    && sdef.getProbes(ON_ENTER).isEmpty()
                    && sdef.getProcessors(ON_ENTER).isEmpty())
                    ? SF_IMMEDIATE : SF_FLUSH;
        }
    }


    /**
     * Checks if any probe looks for return value or thrown exception object. If so,
     * returnProbe will obtain reference to one such probe and retValProbeSlot will
     * be assigned the slot above the locals of the original method.
     *
     * @param origMaxLocals maxLocals of the original method
     */
    private void checkReturnVals(int origMaxLocals) {

        for (SpyContext ctx : ctxs) {
            SpyProbe probe = findReturnProbe(ctx);
            if (probe != null) {
                returnProbe = probe;
            }
        }

        if (returnProbe != null) {
            retValProbeSlot = origMaxLocals;
        }

    } // checkReturnVals()


    /**
     * Returns a probe of the context that needs the return value or the thrown exception object, or null if there
     * is none.
     */
    static SpyProbe findReturnProbe(SpyContext ctx) {
        for (int stage : new int[]{ON_ERROR, ON_RETURN}) {
            for (SpyProbe probe : ctx.getSpyDefinition().getProbes(stage)) {
                if (probe instanceof SpyReturnProbe) {
                    return probe;
                }
            }
        }
        return null;
    }


    /**
     * Emits tracer code on method entry.
     *
     * @param classId     class name (symbol ID)
     * @param methodId    method name (symbol ID)
     * @param signatureId method signature (symbolID)
     * @param probeTraced the method stays traced for a Probe
     * @return number of JVM stack slots consumed
     */
    private int emitTraceEnter(int classId, int methodId, int signatureId, boolean probeTraced) {

        int mid = symbolRegistry.methodId(new SymbolicMethod(classId, methodId, signatureId));
        tracerMatcherSet.setProbeTraced(mid, probeTraced);

        emitLoadInt(mid);

        mv.visitMethodInsn(INVOKESTATIC, SUBMIT_CLASS,
                ENTER_METHOD,
                ENTER_SIGNATURE, false);

        tracerProbesEmitted++;

        return 2;
    }


    /**
     * Emits tracer code on method return.
     *
     * @return number of JVM stack slots consumed
     */
    private int emitTraceReturn() {
        mv.visitMethodInsn(INVOKESTATIC, SUBMIT_CLASS, RETURN_METHOD, RETURN_SIGNATURE, false);

        tracerProbesEmitted++;

        return 0;
    }


    /**
     * Emits tracer code on method error
     *
     * @return number of JVM stack slots consumed
     */
    private int emitTraceError() {
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESTATIC, SUBMIT_CLASS, ERROR_METHOD, ERROR_SIGNATURE, false);

        tracerProbesEmitted++;

        return 1;
    }

    /**
     * Emits bytecode of all probes of given context in given stage (entry point, return, error handling).
     * This method has to be called for each spy context separately. Spy contexts on return/error handling
     * have to be called in reverse order.
     *
     * @param stage stage (ON_ENTER, ON_RETURN, ON_ERROR)
     * @param ctx   spy context
     * @return number of JVM stack slots consumed
     */
    private int emitProbes(int stage, SpyContext ctx) {
        SpyDefinition sdef = ctx.getSpyDefinition();
        List<SpyProbe> probeElements = sdef.getProbes(stage);

        int submitFlags = getSubmitFlags(sdef, stage);

        // Put first 3 arguments of MainSubmitter.submit() onto stack
        emitLoadInt(stage);
        emitLoadInt(ctx.getId());
        emitLoadInt(submitFlags);

        int sd = 3;

        // Create an array with fetched data (or push null)
        if (!probeElements.isEmpty()) {
            emitLoadInt(probeElements.size());
            mv.visitTypeInsn(ANEWARRAY, "java/lang/Object");
            for (int i = 0; i < probeElements.size(); i++) {
                mv.visitInsn(DUP);
                emitLoadInt(i);
                sd = max(sd, probeElements.get(i).emit(this, stage, 0) + 6);
                mv.visitInsn(AASTORE);
            }
        } else {
            mv.visitInsn(ACONST_NULL);
            sd++;
        }

        // Call MainSubmitter.submit()
        mv.visitMethodInsn(INVOKESTATIC, SUBMIT_CLASS, SUBMIT_METHOD, SUBMIT_SIGNATURE);

        spyProbesEmitted++;

        return sd;
    }


    /**
     * Emits instruction that loads integer constant onto JVM stack
     *
     * @param v constant value
     */
    private void emitLoadInt(int v) {
        if (v >= 0 && v <= 5) {
            mv.visitInsn(ICONST_0 + v);
        } else if (v >= Byte.MIN_VALUE && v <= Byte.MAX_VALUE) {
            mv.visitIntInsn(BIPUSH, v);
        } else if (v >= Short.MIN_VALUE && v <= Short.MAX_VALUE) {
            mv.visitIntInsn(SIPUSH, v);
        } else {
            mv.visitLdcInsn(new Integer(v));
        }
    }

}
