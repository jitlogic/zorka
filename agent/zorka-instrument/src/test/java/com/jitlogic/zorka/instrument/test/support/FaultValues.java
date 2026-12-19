package com.jitlogic.zorka.instrument.test.support;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.nio.file.Files;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The values {@link FaultKit} puts into the fields of a record: nulls, unexpected types and objects that throw
 * {@link InjectedFault} whenever they are touched.
 */
public final class FaultValues {

    /** Kinds in the order the kit runs them. */
    public static final String NULL = "null";
    public static final String STRING = "String";
    public static final String INTEGER = "Integer";
    public static final String OBJECT = "Object";
    public static final String OBJECT_ARRAY = "Object[]";
    public static final String HASH_MAP = "HashMap";
    public static final String HOSTILE_OBJECT = "HostileObject";
    public static final String HOSTILE_MAP = "HostileMap";
    public static final String HOSTILE_LIST = "HostileList";
    public static final String HOSTILE_GETTERS = "HostileGetters";

    static final String GETTERS_CLASS = "com.jitlogic.zorka.instrument.test.support.HostileGetters";

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");

    private FaultValues() {
    }

    /** An object whose {@code toString}, {@code hashCode} and {@code equals} throw. */
    public static final class HostileObject {
        @Override
        public String toString() {
            throw new InjectedFault("HostileObject.toString");
        }

        @Override
        public int hashCode() {
            throw new InjectedFault("HostileObject.hashCode");
        }

        @Override
        public boolean equals(Object obj) {
            throw new InjectedFault("HostileObject.equals");
        }
    }

    /** An exception whose accessors throw. */
    public static final class HostileThrowable extends Exception {
        public HostileThrowable() {
            super(null, null, false, false);
        }

        @Override
        public String getMessage() {
            throw new InjectedFault("HostileThrowable.getMessage");
        }

        @Override
        public String getLocalizedMessage() {
            throw new InjectedFault("HostileThrowable.getLocalizedMessage");
        }

        @Override
        public synchronized Throwable getCause() {
            throw new InjectedFault("HostileThrowable.getCause");
        }

        @Override
        public StackTraceElement[] getStackTrace() {
            throw new InjectedFault("HostileThrowable.getStackTrace");
        }

        @Override
        public void printStackTrace(PrintStream s) {
            throw new InjectedFault("HostileThrowable.printStackTrace");
        }

        @Override
        public void printStackTrace(PrintWriter s) {
            throw new InjectedFault("HostileThrowable.printStackTrace");
        }

        @Override
        public String toString() {
            throw new InjectedFault("HostileThrowable.toString");
        }
    }

    /** @return a {@link Map} every method of which (also {@code toString}, {@code hashCode}, {@code equals}) throws */
    public static Map<?, ?> hostileMap() {
        return (Map<?, ?>) hostileProxy(Map.class);
    }

    /**
     * @return a {@link List} every method of which throws, except that {@code iterator()} and
     *         {@code listIterator()} return an iterator whose every method throws
     */
    public static List<?> hostileList() {
        return (List<?>) hostileProxy(List.class);
    }

    private static Object hostileProxy(final Class<?> type) {
        final Object iterator = Proxy.newProxyInstance(FaultValues.class.getClassLoader(),
            new Class<?>[]{ListIterator.class}, new Throwing("iterator"));
        return Proxy.newProxyInstance(FaultValues.class.getClassLoader(), new Class<?>[]{type},
            new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method m, Object[] args) {
                    if (type == List.class && m.getParameterTypes().length == 0
                        && (m.getName().equals("iterator") || m.getName().equals("listIterator"))) {
                        return iterator;
                    }
                    throw new InjectedFault(type.getSimpleName() + "." + m.getName());
                }
            });
    }

    private static final class Throwing implements InvocationHandler {
        private final String what;

        Throwing(String what) {
            this.what = what;
        }

        @Override
        public Object invoke(Object proxy, Method m, Object[] args) {
            throw new InjectedFault(what + "." + m.getName());
        }
    }

    /**
     * @param moduleClass     name of the Module class; public interfaces in its package (found beside its class
     *                        file, read, not loaded) give the method names of the {@code HostileGetters} value.
     *                        May be null.
     * @param renderedChains  the processor chains of the Module as {@link ModuleSnapshot} lines; every Java
     *                        identifier in them gives {@code t()}, {@code getT()} and {@code isT()}
     * @return value by kind, in the order the kit runs them; the {@code null} kind maps to null
     */
    public static Map<String, Object> values(String moduleClass, Collection<String> renderedChains) {
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put(NULL, null);
        ret.put(STRING, "x");
        ret.put(INTEGER, Integer.valueOf(-1));
        ret.put(OBJECT, new Object());
        ret.put(OBJECT_ARRAY, new Object[0]);
        ret.put(HASH_MAP, new java.util.HashMap<Object, Object>());
        ret.put(HOSTILE_OBJECT, new HostileObject());
        ret.put(HOSTILE_MAP, hostileMap());
        ret.put(HOSTILE_LIST, hostileList());
        ret.put(HOSTILE_GETTERS, hostileGetters(moduleClass, renderedChains));
        return ret;
    }

    /** @return kinds whose fault is hostile (the error probe gets a {@link HostileThrowable}) */
    public static boolean isHostile(String kind) {
        return kind.startsWith("Hostile");
    }

    private static Object hostileGetters(String moduleClass, Collection<String> renderedChains) {
        Map<String, String> methods = new LinkedHashMap<String, String>(); // name+descriptor -> name
        Set<String> skip = objectMethodNames();
        Set<String> idents = new TreeSet<String>();
        for (String chain : renderedChains) {
            Matcher m = IDENTIFIER.matcher(chain);
            while (m.find()) {
                idents.add(m.group());
            }
        }
        for (String t : idents) {
            String cap = Character.toUpperCase(t.charAt(0)) + t.substring(1);
            add(methods, skip, t, "()Ljava/lang/Object;");
            add(methods, skip, "get" + cap, "()Ljava/lang/Object;");
            add(methods, skip, "is" + cap, "()Z");
        }
        if (moduleClass != null) {
            for (byte[] iface : publicInterfacesBeside(moduleClass)) {
                new ClassReader(iface).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                        if ((access & Opcodes.ACC_STATIC) == 0 && !name.startsWith("<")) {
                            add(methods, skip, name, desc);
                        }
                        return null;
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
        byte[] bytes = generate(methods);
        ClassLoader child = new ClassLoader(FaultValues.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if (name.equals(GETTERS_CLASS)) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                throw new ClassNotFoundException(name);
            }
        };
        try {
            return child.loadClass(GETTERS_CLASS).getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create HostileGetters for " + moduleClass, e);
        }
    }

    private static void add(Map<String, String> methods, Set<String> skip, String name, String desc) {
        if (!skip.contains(name)) {
            methods.put(name + desc, name);
        }
    }

    private static Set<String> objectMethodNames() {
        Set<String> names = new HashSet<String>();
        for (Method m : Object.class.getDeclaredMethods()) {
            names.add(m.getName());
        }
        for (Method m : Object.class.getMethods()) {
            names.add(m.getName());
        }
        return names;
    }

    private static byte[] generate(Map<String, String> methods) {
        String self = GETTERS_CLASS.replace('.', '/');
        String fault = InjectedFault.class.getName().replace('.', '/');
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, self, null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        for (Map.Entry<String, String> e : methods.entrySet()) {
            String name = e.getValue();
            String desc = e.getKey().substring(name.length());
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
            mv.visitCode();
            mv.visitTypeInsn(Opcodes.NEW, fault);
            mv.visitInsn(Opcodes.DUP);
            mv.visitLdcInsn(name);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, fault, "<init>", "(Ljava/lang/String;)V", false);
            mv.visitInsn(Opcodes.ATHROW);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Class file bytes of the public interfaces in the package of the class; read from the class path, not loaded. */
    private static List<byte[]> publicInterfacesBeside(String className) {
        String path = className.replace('.', '/') + ".class";
        URL url = FaultValues.class.getClassLoader().getResource(path);
        List<byte[]> ret = new java.util.ArrayList<byte[]>();
        if (url == null) {
            throw new IllegalStateException("No class file for " + className);
        }
        if (!"file".equals(url.getProtocol())) {
            throw new IllegalStateException("Module class is not in a directory: " + url);
        }
        try {
            File dir = new File(url.toURI()).getParentFile();
            File[] files = dir.listFiles();
            if (files == null) {
                return ret;
            }
            java.util.Arrays.sort(files);
            for (File f : files) {
                if (f.getName().endsWith(".class")) {
                    byte[] bytes = Files.readAllBytes(f.toPath());
                    int access = new ClassReader(bytes).getAccess();
                    if ((access & Opcodes.ACC_INTERFACE) != 0 && (access & Opcodes.ACC_PUBLIC) != 0) {
                        ret.add(bytes);
                    }
                }
            }
        } catch (IOException | java.net.URISyntaxException e) {
            throw new IllegalStateException("Cannot read interfaces beside " + className, e);
        }
        return ret;
    }
}
