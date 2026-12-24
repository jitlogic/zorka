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

import com.jitlogic.zorka.api.DynView;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Generates the glue class of one (interface, receiver class) pair: for every interface method a body that calls
 * the receiver's method straight, by a descriptor read from the receiver's class files, or - when there is no
 * such descriptor - reflectively through {@link GlueSupport}.
 *
 * <p>Nothing here loads an application class: descriptors are strings, the bodies are straight-line code whose
 * only type checks are {@code checkcast} to the exact descriptor type, and every branching conversion is a
 * static helper of {@link GlueSupport}. Frames are written by hand (two {@code F_SAME1} handlers per method),
 * because computing them would load classes.</p>
 */
final class GlueBuilder {

    private static final AtomicInteger SEQ = new AtomicInteger();

    private static final String PACKAGE = "com/jitlogic/zorka/glue/";

    private static final String OBJECT = "java/lang/Object";
    private static final String CTX = Type.getInternalName(GlueContext.class);
    private static final String CTX_DESC = Type.getDescriptor(GlueContext.class);
    private static final String SUPPORT = Type.getInternalName(GlueSupport.class);
    private static final String FACTORY = Type.getInternalName(GlueFactory.class);

    private static final Type T_OBJECT = Type.getType(Object.class);

    /** How one value is converted between the interface's type and the receiver's. */
    private enum Conv {
        /** Identical types. */
        SAME,
        /** Primitive to its wrapper (or to Object). */
        BOX,
        /** Wrapper (or Object) to the primitive; null becomes 0 / false. */
        UNBOX,
        /** Object (or a reference of the receiver) to a type of the target. */
        CHECKCAST,
        /** Reference to Object. */
        NONE,
        /** Result discarded. */
        POP,
        /** Return value wrapped in glue of a local interface. */
        NESTED
    }

    /** A method of the receiver an interface method is bound to, and the conversions it takes. */
    private static final class Binding {
        final MethodTable.Entry target;
        final Conv[] params;
        final Conv ret;
        final int cost;

        Binding(MethodTable.Entry target, Conv[] params, Conv ret) {
            this.target = target;
            this.params = params;
            this.ret = ret;
            int c = ret == Conv.SAME ? 0 : 1;
            for (Conv p : params) {
                c += p == Conv.SAME ? 0 : 1;
            }
            this.cost = c;
        }
    }

    private final DynImpl dyn;
    private final Class<?> iface;
    private final Class<?> receiver;
    private final List<Method> methods;
    private final String self;

    private GlueBuilder(DynImpl dyn, Class<?> iface, Class<?> receiver) {
        this.dyn = dyn;
        this.iface = iface;
        this.receiver = receiver;
        this.methods = glued(iface);
        String simple = iface.getSimpleName();
        this.self = PACKAGE + (simple.isEmpty() ? "Glue" : simple) + "$G" + SEQ.incrementAndGet();
    }

    /** A factory of glue objects for receivers of class {@code receiver}: an instance of the class generated next to the glue class. */
    static GlueFactory build(DynImpl dyn, Class<?> iface, Class<?> receiver) throws Exception {
        return new GlueBuilder(dyn, iface, receiver).build();
    }

    // ---- methods to implement -----------------------------------------------------------------------------------

    private static boolean isObjectMethod(Method m) {
        Class<?>[] p = m.getParameterTypes();
        switch (m.getName()) {
            case "equals":
                return p.length == 1 && p[0] == Object.class;
            case "hashCode":
            case "toString":
                return p.length == 0;
            default:
                return false;
        }
    }

    /** Abstract methods of the interface (default and static ones are left alone), each (name, descriptor) once. */
    private static List<Method> glued(Class<?> iface) {
        List<Method> r = new ArrayList<Method>();
        Set<String> seen = new HashSet<String>();
        for (Method m : iface.getMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || !Modifier.isAbstract(m.getModifiers()) || isObjectMethod(m)) {
                continue;
            }
            if (seen.add(m.getName() + Type.getMethodDescriptor(m))) {
                r.add(m);
            }
        }
        return r;
    }

    // ---- binding ------------------------------------------------------------------------------------------------

    /** Class chain of the receiver, then its interfaces breadth-first: most specific declarer first. */
    private static List<Class<?>> supertypes(Class<?> c) {
        Set<Class<?>> r = new LinkedHashSet<Class<?>>();
        ArrayDeque<Class<?>> queue = new ArrayDeque<Class<?>>();
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            r.add(k);
            Collections.addAll(queue, k.getInterfaces());
        }
        while (!queue.isEmpty()) {
            Class<?> i = queue.poll();
            if (r.add(i)) {
                Collections.addAll(queue, i.getInterfaces());
            }
        }
        return new ArrayList<Class<?>>(r);
    }

    private static boolean isPrimitive(Type t) {
        return t.getSort() >= Type.BOOLEAN && t.getSort() <= Type.DOUBLE;
    }

    private static boolean isReference(Type t) {
        return t.getSort() == Type.OBJECT || t.getSort() == Type.ARRAY;
    }

    private static Type wrapper(Type p) {
        switch (p.getSort()) {
            case Type.BOOLEAN: return Type.getType(Boolean.class);
            case Type.CHAR: return Type.getType(Character.class);
            case Type.BYTE: return Type.getType(Byte.class);
            case Type.SHORT: return Type.getType(Short.class);
            case Type.INT: return Type.getType(Integer.class);
            case Type.LONG: return Type.getType(Long.class);
            case Type.FLOAT: return Type.getType(Float.class);
            case Type.DOUBLE: return Type.getType(Double.class);
            default: return null;
        }
    }

    /** The primitive type {@code w} wraps, null when it is not a wrapper. */
    private static Type primitiveOf(Type w) {
        if (w.getSort() != Type.OBJECT) {
            return null;
        }
        for (int s = Type.BOOLEAN; s <= Type.DOUBLE; s++) {
            Type p = primitive(s);
            if (w.equals(wrapper(p))) {
                return p;
            }
        }
        return null;
    }

    private static Type primitive(int sort) {
        switch (sort) {
            case Type.BOOLEAN: return Type.BOOLEAN_TYPE;
            case Type.CHAR: return Type.CHAR_TYPE;
            case Type.BYTE: return Type.BYTE_TYPE;
            case Type.SHORT: return Type.SHORT_TYPE;
            case Type.INT: return Type.INT_TYPE;
            case Type.LONG: return Type.LONG_TYPE;
            case Type.FLOAT: return Type.FLOAT_TYPE;
            default: return Type.DOUBLE_TYPE;
        }
    }

    /** Conversion of a parameter of the interface ({@code p}) to the receiver's ({@code q}); null when there is none. */
    private static Conv paramConv(Type p, Type q) {
        if (p.equals(q)) {
            return Conv.SAME;
        }
        if (isPrimitive(p)) {
            return q.equals(wrapper(p)) || q.equals(T_OBJECT) ? Conv.BOX : null;
        }
        if (q.equals(T_OBJECT)) {
            return Conv.NONE;
        }
        Type unwrapped = primitiveOf(p);
        if (unwrapped != null && unwrapped.equals(q)) {
            return Conv.UNBOX;
        }
        if (p.equals(T_OBJECT)) {
            return isPrimitive(q) ? Conv.UNBOX : Conv.CHECKCAST;
        }
        return null;
    }

    /** Conversion of a return value of the receiver ({@code r}) to the interface's ({@code j}); null when there is none. */
    private static Conv returnConv(Class<?> jc, Type j, Type r) {
        if (j.equals(r)) {
            return Conv.SAME;
        }
        if (j.getSort() == Type.VOID) {
            return Conv.POP;
        }
        if (r.getSort() == Type.VOID) {
            return null;
        }
        if (j.equals(T_OBJECT)) {
            return isPrimitive(r) ? Conv.BOX : Conv.NONE;
        }
        if (isPrimitive(j)) {
            return r.equals(wrapper(j)) ? Conv.UNBOX : null;
        }
        if (isPrimitive(r)) {
            return j.equals(wrapper(r)) ? Conv.BOX : null;
        }
        if (DynImpl.isJdk(jc)) {
            return Conv.CHECKCAST;
        }
        return jc.isInterface() ? Conv.NESTED : null;
    }

    private static Binding bind(Method m, MethodTable.Entry e) {
        Class<?>[] pc = m.getParameterTypes();
        Type[] q = Type.getArgumentTypes(e.desc);
        Conv[] params = new Conv[pc.length];
        for (int i = 0; i < pc.length; i++) {
            params[i] = paramConv(Type.getType(pc[i]), q[i]);
            if (params[i] == null) {
                return null;
            }
        }
        Conv ret = returnConv(m.getReturnType(), Type.getType(m.getReturnType()), Type.getReturnType(e.desc));
        return ret != null ? new Binding(e, params, ret) : null;
    }

    private static final class Bound {
        final Binding binding;
        final String reason;

        Bound(Binding binding, String reason) {
            this.binding = binding;
            this.reason = reason;
        }
    }

    private Bound bind(Method m, List<Class<?>> supertypes) {
        String desc = Type.getMethodDescriptor(m);
        List<MethodTable.Entry> candidates = new ArrayList<MethodTable.Entry>();
        Set<String> descs = new HashSet<String>();
        for (Class<?> t : supertypes) {
            for (MethodTable.Entry e : MethodTable.of(t).find(m.getName(), m.getParameterTypes().length)) {
                if (descs.add(e.desc)) {
                    candidates.add(e);
                }
            }
        }
        if (candidates.isEmpty()) {
            return new Bound(null, "no public method " + m.getName() + "/" + m.getParameterTypes().length);
        }
        // Rank by (cost, bridge): a compiler bridge ties with the method it bridges (covariant return through a JDK
        // supertype, both one CHECKCAST), so on a cost tie the non-bridge wins and bridges only tie with bridges.
        Binding best = null;
        boolean bestBridge = false;
        boolean tie = false;
        List<String> tied = new ArrayList<String>();
        for (MethodTable.Entry e : candidates) {
            if (e.desc.equals(desc)) {
                return new Bound(bind(m, e), null);
            }
            Binding b = bind(m, e);
            if (b == null) {
                continue;
            }
            if (best == null || b.cost < best.cost || (b.cost == best.cost && bestBridge && !e.bridge)) {
                best = b;
                bestBridge = e.bridge;
                tie = false;
                tied.clear();
                tied.add(e.desc);
            } else if (b.cost == best.cost && e.bridge == bestBridge) {
                tie = true;
                tied.add(e.desc);
            }
        }
        if (best == null) {
            return new Bound(null, "no compatible method among " + describe(candidates));
        }
        return tie ? new Bound(null, "ambiguous: " + tied) : new Bound(best, null);
    }

    private static List<String> describe(List<MethodTable.Entry> es) {
        List<String> r = new ArrayList<String>();
        for (MethodTable.Entry e : es) {
            r.add(e.name + e.desc);
        }
        return r;
    }

    // ---- class generation ---------------------------------------------------------------------------------------

    private GlueFactory build() throws Exception {
        List<Class<?>> supertypes = supertypes(receiver);
        Binding[] bindings = new Binding[methods.size()];
        String[] reasons = new String[methods.size()];
        for (int i = 0; i < bindings.length; i++) {
            Bound b = bind(methods.get(i), supertypes);
            bindings[i] = b.binding;
            reasons[i] = b.reason;
        }

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                throw new IllegalStateException("glue must not need common super classes: " + a + ", " + b);
            }
        };
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER | Opcodes.ACC_SYNTHETIC,
                self, null, OBJECT, new String[]{Type.getInternalName(iface)});
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "ctx", CTX_DESC, null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "r", "Ljava/lang/Object;", null, null).visitEnd();
        constructor(cw);
        objectMethods(cw);

        Method[] ms = methods.toArray(new Method[0]);
        DynView<?>[] results = new DynView<?>[ms.length];
        for (int i = 0; i < ms.length; i++) {
            if (bindings[i] != null && bindings[i].ret == Conv.NESTED) {
                results[i] = dyn.view(ms[i].getReturnType());
            }
        }
        GlueContext ctx = new GlueContext(dyn, iface, ms, results, receiver.getName(), dyn.warned(iface, receiver));
        for (int i = 0; i < ms.length; i++) {
            method(cw, ms[i], i, bindings[i]);
            if (bindings[i] == null) {
                ctx.warnOnce(i, "Dyn.as(" + iface.getName() + ") on " + receiver.getName() + ": " + ms[i].getName()
                        + " is called reflectively: " + reasons[i]);
            }
        }
        cw.visitEnd();

        Map<String, Class<?>> bridged = new HashMap<String, Class<?>>();
        bridge(bridged, iface);
        bridge(bridged, GlueFactory.class);
        bridge(bridged, GlueSupport.class);
        bridge(bridged, GlueContext.class);
        for (Method m : ms) {
            Class<?> rt = m.getReturnType();
            if (rt.isInterface() && !DynImpl.isJdk(rt)) {
                bridge(bridged, rt);
            }
        }
        GlueLoader loader = new GlueLoader(receiver.getClassLoader(), bridged);
        loader.define(self.replace('/', '.'), cw.toByteArray());
        Class<?> f = loader.define(self.replace('/', '.') + "$F", factory());
        return (GlueFactory) f.getConstructor(GlueContext.class).newInstance(ctx);
    }

    private static void bridge(Map<String, Class<?>> map, Class<?> c) {
        map.put(c.getName(), c);
    }

    private void constructor(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + CTX_DESC + "Ljava/lang/Object;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT, "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, self, "ctx", CTX_DESC);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitFieldInsn(Opcodes.PUTFIELD, self, "r", "Ljava/lang/Object;");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * The class of the factory: it sits next to the glue class instead of being it, so no interface method can
     * clash with {@code wrap} and glue objects do not show {@link GlueFactory}.
     */
    private byte[] factory() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String a, String b) {
                throw new IllegalStateException("glue must not need common super classes: " + a + ", " + b);
            }
        };
        String f = self + "$F";
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER | Opcodes.ACC_SYNTHETIC,
                f, null, OBJECT, new String[]{FACTORY});
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "ctx", CTX_DESC, null, null).visitEnd();

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + CTX_DESC + ")V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT, "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, f, "ctx", CTX_DESC);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "wrap", "(Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, self);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, f, "ctx", CTX_DESC);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, self, "<init>", "(" + CTX_DESC + "Ljava/lang/Object;)V", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code equals}, {@code hashCode} and {@code toString} go to the receiver, as with the Proxy fallback. */
    private void objectMethods(ClassWriter cw) {
        MethodVisitor eq = cw.visitMethod(Opcodes.ACC_PUBLIC, "equals", "(Ljava/lang/Object;)Z", null, null);
        eq.visitCode();
        loadReceiver(eq);
        eq.visitVarInsn(Opcodes.ALOAD, 1);
        eq.visitMethodInsn(Opcodes.INVOKEVIRTUAL, OBJECT, "equals", "(Ljava/lang/Object;)Z", false);
        eq.visitInsn(Opcodes.IRETURN);
        eq.visitMaxs(0, 0);
        eq.visitEnd();

        MethodVisitor hc = cw.visitMethod(Opcodes.ACC_PUBLIC, "hashCode", "()I", null, null);
        hc.visitCode();
        loadReceiver(hc);
        hc.visitMethodInsn(Opcodes.INVOKEVIRTUAL, OBJECT, "hashCode", "()I", false);
        hc.visitInsn(Opcodes.IRETURN);
        hc.visitMaxs(0, 0);
        hc.visitEnd();

        MethodVisitor ts = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        ts.visitCode();
        loadReceiver(ts);
        ts.visitMethodInsn(Opcodes.INVOKEVIRTUAL, OBJECT, "toString", "()Ljava/lang/String;", false);
        ts.visitInsn(Opcodes.ARETURN);
        ts.visitMaxs(0, 0);
        ts.visitEnd();
    }

    private void loadReceiver(MethodVisitor mv) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, self, "r", "Ljava/lang/Object;");
    }

    private void method(ClassWriter cw, Method m, int idx, Binding b) {
        String desc = Type.getMethodDescriptor(m);
        Type[] args = Type.getArgumentTypes(desc);
        Type ret = Type.getReturnType(desc);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, m.getName(), desc, null, null);
        mv.visitCode();
        Label start = new Label();
        Label end = new Label();
        Label onException = new Label();
        Label onLinkage = new Label();
        mv.visitTryCatchBlock(start, end, onException, "java/lang/Exception");
        mv.visitTryCatchBlock(start, end, onLinkage, "java/lang/LinkageError");
        mv.visitLabel(start);
        if (b != null) {
            direct(mv, idx, args, ret, b);
        } else {
            reflective(mv, idx, args, ret);
        }
        mv.visitLabel(end);
        mv.visitInsn(ret.getOpcode(Opcodes.IRETURN));

        handler(mv, onException, "java/lang/Exception", idx, ret);
        handler(mv, onLinkage, "java/lang/LinkageError", idx, ret);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** The exception is on the stack; the frame has exactly that type, so the verifier has nothing to look up. */
    private void handler(MethodVisitor mv, Label l, String type, int idx, Type ret) {
        mv.visitLabel(l);
        mv.visitFrame(Opcodes.F_SAME1, 0, null, 1, new Object[]{type});
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, self, "ctx", CTX_DESC);
        pushInt(mv, idx);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, SUPPORT, "failed", "(L" + type + ";" + CTX_DESC + "I)V", false);
        switch (ret.getSort()) {
            case Type.VOID:
                break;
            case Type.LONG:
                mv.visitInsn(Opcodes.LCONST_0);
                break;
            case Type.FLOAT:
                mv.visitInsn(Opcodes.FCONST_0);
                break;
            case Type.DOUBLE:
                mv.visitInsn(Opcodes.DCONST_0);
                break;
            case Type.OBJECT:
            case Type.ARRAY:
                mv.visitInsn(Opcodes.ACONST_NULL);
                break;
            default:
                mv.visitInsn(Opcodes.ICONST_0);
        }
        mv.visitInsn(ret.getOpcode(Opcodes.IRETURN));
    }

    private static void pushInt(MethodVisitor mv, int n) {
        if (n >= -1 && n <= 5) {
            mv.visitInsn(Opcodes.ICONST_0 + n);
        } else if (n >= Byte.MIN_VALUE && n <= Byte.MAX_VALUE) {
            mv.visitIntInsn(Opcodes.BIPUSH, n);
        } else if (n >= Short.MIN_VALUE && n <= Short.MAX_VALUE) {
            mv.visitIntInsn(Opcodes.SIPUSH, n);
        } else {
            mv.visitLdcInsn(n);
        }
    }

    /** {@code checkcast} operand: internal name of a class, descriptor of an array. */
    private static String castName(Type t) {
        return t.getSort() == Type.ARRAY ? t.getDescriptor() : t.getInternalName();
    }

    private void direct(MethodVisitor mv, int idx, Type[] args, Type ret, Binding b) {
        MethodTable.Entry e = b.target;
        loadReceiver(mv);
        mv.visitTypeInsn(Opcodes.CHECKCAST, e.owner);
        Type[] targetArgs = Type.getArgumentTypes(e.desc);
        int slot = 1;
        for (int i = 0; i < args.length; i++) {
            mv.visitVarInsn(args[i].getOpcode(Opcodes.ILOAD), slot);
            slot += args[i].getSize();
            convertParam(mv, b.params[i], args[i], targetArgs[i]);
        }
        mv.visitMethodInsn(e.ownerIsInterface ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL, e.owner, e.name, e.desc,
                e.ownerIsInterface);
        convertReturn(mv, idx, b.ret, ret, Type.getReturnType(e.desc));
    }

    /** A parameter of the interface ({@code p}) on the stack becomes one of the target's ({@code q}). */
    private static void convertParam(MethodVisitor mv, Conv c, Type p, Type q) {
        switch (c) {
            case BOX:
                box(mv, p);
                break;
            case UNBOX:
                unbox(mv, q);
                break;
            case CHECKCAST:
                mv.visitTypeInsn(Opcodes.CHECKCAST, castName(q));
                break;
            default:
        }
    }

    /** A value returned by the target ({@code r}) of method {@code idx} on the stack becomes the interface's ({@code j}). */
    private void convertReturn(MethodVisitor mv, int idx, Conv c, Type j, Type r) {
        switch (c) {
            case BOX:
                box(mv, r);
                break;
            case UNBOX:
                unbox(mv, j);
                break;
            case CHECKCAST:
                mv.visitTypeInsn(Opcodes.CHECKCAST, castName(j));
                break;
            case POP:
                mv.visitInsn(r.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
                break;
            case NESTED:
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, self, "ctx", CTX_DESC);
                pushInt(mv, idx);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, SUPPORT, "as",
                        "(Ljava/lang/Object;" + CTX_DESC + "I)Ljava/lang/Object;", false);
                mv.visitTypeInsn(Opcodes.CHECKCAST, castName(j));
                break;
            default:
        }
    }

    private static void box(MethodVisitor mv, Type prim) {
        Type w = wrapper(prim);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, w.getInternalName(), "valueOf",
                "(" + prim.getDescriptor() + ")" + w.getDescriptor(), false);
    }

    /** {@code Object} on the stack to primitive {@code prim}, null becoming 0 / false. */
    private static void unbox(MethodVisitor mv, Type prim) {
        String n = wrapper(prim).getInternalName();
        n = n.substring(n.lastIndexOf('/') + 1);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, SUPPORT, "unbox" + (n.equals("Integer") ? "Int" : n.equals("Character") ? "Char" : n),
                "(Ljava/lang/Object;)" + prim.getDescriptor(), false);
    }

    /** Boxes the arguments into an array and calls {@link GlueSupport#call}; the result is converted from Object. */
    private void reflective(MethodVisitor mv, int idx, Type[] args, Type ret) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, self, "ctx", CTX_DESC);
        pushInt(mv, idx);
        loadReceiver(mv);
        pushInt(mv, args.length);
        mv.visitTypeInsn(Opcodes.ANEWARRAY, OBJECT);
        int slot = 1;
        for (int i = 0; i < args.length; i++) {
            mv.visitInsn(Opcodes.DUP);
            pushInt(mv, i);
            mv.visitVarInsn(args[i].getOpcode(Opcodes.ILOAD), slot);
            slot += args[i].getSize();
            if (isPrimitive(args[i])) {
                box(mv, args[i]);
            }
            mv.visitInsn(Opcodes.AASTORE);
        }
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, SUPPORT, "call",
                "(" + CTX_DESC + "ILjava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;", false);
        Conv c;
        if (ret.getSort() == Type.VOID) {
            c = Conv.POP;
        } else if (ret.equals(T_OBJECT)) {
            c = Conv.NONE;
        } else {
            c = isPrimitive(ret) ? Conv.UNBOX : Conv.CHECKCAST;
        }
        convertReturn(mv, idx, c, ret, T_OBJECT);
    }
}
