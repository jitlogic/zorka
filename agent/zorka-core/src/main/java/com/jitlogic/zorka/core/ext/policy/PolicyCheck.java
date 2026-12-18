package com.jitlogic.zorka.core.ext.policy;

import com.jitlogic.zorka.core.ext.policy.PolicyViolation.Kind;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Bytecode policy for Extension classes: the classes may reference only JDK classes, the Extension API, the
 * classes being checked and explicitly allowed prefixes, and may not call the forbidden members (class loading,
 * threads, process control, reflection hacks). It is basic protection, not a sandbox. Immutable and thread-safe.
 */
public final class PolicyCheck {

    private static final String API_PREFIX = "com.jitlogic.zorka.api.";

    private static final String HEADER = "<header>";

    private final List<String> prefixes;

    private PolicyCheck(List<String> prefixes) {
        this.prefixes = Collections.unmodifiableList(prefixes);
    }

    /** @return policy that allows JDK packages, {@code com.jitlogic.zorka.api.} and the checked classes */
    public static PolicyCheck extensionPolicy() {
        List<String> p = new ArrayList<String>();
        p.add(API_PREFIX);
        return new PolicyCheck(p);
    }

    /**
     * @param binaryNamePrefix class name prefix with dots, e.g. {@code com.jitlogic.zorka.instrument.agent.}
     * @return copy of this policy that allows one more prefix
     */
    public PolicyCheck allowPrefix(String binaryNamePrefix) {
        List<String> p = new ArrayList<String>(prefixes);
        p.add(binaryNamePrefix);
        return new PolicyCheck(p);
    }

    /**
     * Checks every {@code *.class} entry of a jar (including {@code META-INF/versions/**}, except
     * {@code module-info.class}). Jar signatures are not verified: the check reads bytes only, verification is the
     * class loader's job.
     */
    public List<PolicyViolation> checkJar(File jar) throws IOException {
        List<String> names = new ArrayList<String>();
        List<byte[]> classes = new ArrayList<byte[]>();
        try (JarFile jf = new JarFile(jar, false)) {
            Enumeration<JarEntry> entries = jf.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                if (e.isDirectory() || !isClassFile(e.getName())) {
                    continue;
                }
                try (InputStream is = jf.getInputStream(e)) {
                    names.add(e.getName());
                    classes.add(readAll(is));
                }
            }
        }
        return run(names, classes);
    }

    /**
     * Checks the {@code *.class} files under {@code root} whose binary name starts with one of the prefixes (all
     * of them if there are none).
     */
    public List<PolicyViolation> checkDirectory(File root, String... packagePrefixes) throws IOException {
        Path base = root.toPath();
        List<Path> files = new ArrayList<Path>();
        try (Stream<Path> walk = Files.walk(base)) {
            walk.filter(Files::isRegularFile).forEach(files::add);
        }
        List<String> names = new ArrayList<String>();
        List<byte[]> classes = new ArrayList<byte[]>();
        for (Path f : files) {
            String rel = base.relativize(f).toString().replace(File.separatorChar, '/');
            if (!isClassFile(rel) || !matches(rel.substring(0, rel.length() - 6).replace('/', '.'), packagePrefixes)) {
                continue;
            }
            names.add(rel);
            classes.add(Files.readAllBytes(f));
        }
        return run(names, classes);
    }

    /** Checks class files given as bytes. An unparseable one is reported as {@code #<index>}. */
    public List<PolicyViolation> checkClasses(Collection<byte[]> classFiles) {
        List<String> names = new ArrayList<String>();
        List<byte[]> classes = new ArrayList<byte[]>(classFiles);
        for (int i = 0; i < classes.size(); i++) {
            names.add("#" + i);
        }
        return run(names, classes);
    }

    private static boolean isClassFile(String path) {
        if (!path.endsWith(".class")) {
            return false;
        }
        String last = path.substring(path.lastIndexOf('/') + 1);
        return !"module-info.class".equals(last);
    }

    private static boolean matches(String binaryName, String[] packagePrefixes) {
        if (packagePrefixes == null || packagePrefixes.length == 0) {
            return true;
        }
        for (String p : packagePrefixes) {
            if (binaryName.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    private static byte[] readAll(InputStream is) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    // ---------------------------------------------------------------------------------------------------------

    private List<PolicyViolation> run(List<String> names, List<byte[]> classes) {
        // Own classes are the ones that parse completely, so each class is checked first against the other
        // prefixes, and references to own classes are dropped afterwards.
        Set<String> own = new HashSet<String>();
        List<Collector> parsed = new ArrayList<Collector>();
        Map<String, PolicyViolation> found = new LinkedHashMap<String, PolicyViolation>();
        for (int i = 0; i < classes.size(); i++) {
            try {
                Collector c = new Collector();
                new ClassReader(classes.get(i)).accept(new Visitor(c), ClassReader.SKIP_FRAMES);
                own.add(c.className);
                parsed.add(c);
            } catch (RuntimeException e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.toString();
                merge(found, new PolicyViolation(names.get(i), HEADER, -1, Kind.UNREADABLE, msg));
            }
        }
        for (Collector c : parsed) {
            for (PolicyViolation v : c.result()) {
                if (v.kind() != Kind.NOT_ALLOWED || !own.contains(v.target())) {
                    merge(found, v);
                }
            }
        }

        List<PolicyViolation> result = new ArrayList<PolicyViolation>(found.values());
        Collections.sort(result, ORDER);
        return result;
    }

    private static void merge(Map<String, PolicyViolation> found, PolicyViolation v) {
        String key = v.className() + '\n' + v.location() + '\n' + v.kind() + '\n' + v.target();
        PolicyViolation old = found.get(key);
        if (old == null || (v.line() > 0 && (old.line() <= 0 || v.line() < old.line()))) {
            found.put(key, v);
        }
    }

    private static final Comparator<PolicyViolation> ORDER = new Comparator<PolicyViolation>() {
        @Override
        public int compare(PolicyViolation a, PolicyViolation b) {
            int c = a.className().compareTo(b.className());
            if (c == 0) {
                c = a.location().compareTo(b.location());
            }
            if (c == 0) {
                c = Integer.compare(a.line(), b.line());
            }
            if (c == 0) {
                c = a.target().compareTo(b.target());
            }
            return c;
        }
    };

    // ---------------------------------------------------------------------------------------------------------

    private static boolean forbiddenMember(String owner, String name) {
        switch (owner) {
            case "java/lang/Class":
                return "forName".equals(name);
            case "java/lang/ClassLoader":
            case "java/security/SecureClassLoader":
            case "java/net/URLClassLoader":
            case "java/util/concurrent/Executors":
            case "java/util/Timer":
                return true;
            case "java/lang/Thread":
                return "setContextClassLoader".equals(name) || "<init>".equals(name) || "start".equals(name);
            case "java/lang/System":
                return "exit".equals(name);
            case "java/lang/Runtime":
                return "halt".equals(name) || "exec".equals(name) || "addShutdownHook".equals(name);
            default:
                return "setAccessible".equals(name) && owner.startsWith("java/lang/reflect/");
        }
    }

    private static boolean forbiddenClass(String internalName) {
        return "sun/misc/Unsafe".equals(internalName) || internalName.startsWith("java/lang/instrument/");
    }

    /**
     * Collects the violations of one class; keeps the current location and line. References to the other checked
     * classes are reported as {@code NOT_ALLOWED} here and dropped by {@link #run}.
     */
    private final class Collector {

        private final Map<String, PolicyViolation> found = new LinkedHashMap<String, PolicyViolation>();
        private String className = "";
        private String location = HEADER;
        private int line = -1;

        List<PolicyViolation> result() {
            return new ArrayList<PolicyViolation>(found.values());
        }

        void enter(String location) {
            this.location = location;
            this.line = -1;
        }

        void line(int line) {
            this.line = line;
        }

        /** A class given by internal name (or an array descriptor, as in {@code anewarray}). */
        void type(String internalName) {
            if (internalName == null) {
                return;
            }
            if (internalName.charAt(0) == '[') {
                type(Type.getType(internalName));
            } else {
                classRef(internalName);
            }
        }

        void type(Type t) {
            if (t.getSort() == Type.ARRAY) {
                t = t.getElementType();
            }
            if (t.getSort() == Type.OBJECT) {
                classRef(t.getInternalName());
            }
        }

        /** Field descriptor or method descriptor. */
        void desc(String descriptor) {
            if (descriptor.charAt(0) == '(') {
                Type m = Type.getMethodType(descriptor);
                for (Type a : m.getArgumentTypes()) {
                    type(a);
                }
                type(m.getReturnType());
            } else {
                type(Type.getType(descriptor));
            }
        }

        void member(String owner, String name, String descriptor) {
            if (forbiddenMember(owner, name)) {
                report(Kind.FORBIDDEN, owner.replace('/', '.') + "." + name);
            } else {
                type(owner);
            }
            desc(descriptor);
        }

        void handle(Handle h) {
            member(h.getOwner(), h.getName(), h.getDesc());
        }

        void constant(Object value) {
            if (value instanceof Type) {
                Type t = (Type) value;
                if (t.getSort() == Type.METHOD) {
                    desc(t.getDescriptor());
                } else {
                    type(t);
                }
            } else if (value instanceof Handle) {
                handle((Handle) value);
            } else if (value instanceof ConstantDynamic) {
                ConstantDynamic cd = (ConstantDynamic) value;
                desc(cd.getDescriptor());
                handle(cd.getBootstrapMethod());
                for (int i = 0; i < cd.getBootstrapMethodArgumentCount(); i++) {
                    constant(cd.getBootstrapMethodArgument(i));
                }
            }
        }

        private void classRef(String internalName) {
            if (forbiddenClass(internalName)) {
                report(Kind.FORBIDDEN, internalName.replace('/', '.'));
                return;
            }
            String binary = internalName.replace('/', '.');
            if (!allowed(binary)) {
                report(Kind.NOT_ALLOWED, binary);
            }
        }

        private boolean allowed(String binary) {
            if (JdkPackages.contains(binary)) {
                return true;
            }
            for (String p : prefixes) {
                if (binary.startsWith(p)) {
                    return true;
                }
            }
            return false;
        }

        private void report(Kind kind, String target) {
            merge(found, new PolicyViolation(className, location, line, kind, target));
        }
    }

    private static final class Visitor extends ClassVisitor {

        private final Collector c;

        Visitor(Collector c) {
            super(Opcodes.ASM9);
            this.c = c;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName,
                          String[] interfaces) {
            c.className = name.replace('/', '.');
            c.enter(HEADER);
            c.type(superName);
            if (interfaces != null) {
                for (String i : interfaces) {
                    c.type(i);
                }
            }
        }

        @Override
        public org.objectweb.asm.FieldVisitor visitField(int access, String name, String descriptor,
                                                         String signature, Object value) {
            c.enter("field " + name);
            c.desc(descriptor);
            return null;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                                         String[] exceptions) {
            c.enter("method " + name + descriptor);
            c.desc(descriptor);
            if (exceptions != null) {
                for (String e : exceptions) {
                    c.type(e);
                }
            }
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                    c.type(type);
                }

                @Override
                public void visitLineNumber(int line, Label start) {
                    c.line(line);
                }

                @Override
                public void visitTypeInsn(int opcode, String type) {
                    c.type(type);
                }

                @Override
                public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                    c.member(owner, name, descriptor);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String name, String descriptor,
                                            boolean isInterface) {
                    c.member(owner, name, descriptor);
                }

                @Override
                public void visitInvokeDynamicInsn(String name, String descriptor, Handle bsm, Object... args) {
                    c.desc(descriptor);
                    c.handle(bsm);
                    for (Object a : args) {
                        c.constant(a);
                    }
                }

                @Override
                public void visitLdcInsn(Object value) {
                    c.constant(value);
                }

                @Override
                public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
                    c.desc(descriptor);
                }
            };
        }
    }
}
