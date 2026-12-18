package com.jitlogic.zorka.instrument.test.support;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

/**
 * Finds calls that look classes up by name: {@code Class.forName}, any {@code loadClass} and
 * {@code MethodHandles.Lookup.findClass}. Module code must contain none of them.
 */
public final class ClassLoadingCallScanner {

    private ClassLoadingCallScanner() {
    }

    /**
     * @param root            directory of class files
     * @param classPathPrefix only class files whose path below {@code root} starts with it are scanned
     *                        ({@code "com/acme/Foo"} scans {@code Foo} and its inner classes; empty scans all)
     * @return {@code "<class>.<method>: <owner>.<name>"}, one per call, sorted
     */
    public static List<String> scan(File root, String classPathPrefix) throws IOException {
        Path base = root.toPath();
        List<Path> files = new ArrayList<Path>();
        try (Stream<Path> walk = Files.walk(base)) {
            walk.filter(Files::isRegularFile).forEach(files::add);
        }
        final List<String> found = new ArrayList<String>();
        for (Path f : files) {
            String rel = base.relativize(f).toString().replace(File.separatorChar, '/');
            if (!rel.endsWith(".class") || !rel.startsWith(classPathPrefix)) {
                continue;
            }
            new ClassReader(Files.readAllBytes(f)).accept(new Visitor(found), ClassReader.SKIP_FRAMES);
        }
        Collections.sort(found);
        return found;
    }

    private static boolean isLookup(String owner, String name) {
        return ("java/lang/Class".equals(owner) && "forName".equals(name))
            || "loadClass".equals(name)
            || ("java/lang/invoke/MethodHandles$Lookup".equals(owner) && "findClass".equals(name));
    }

    private static final class Visitor extends ClassVisitor {

        private final List<String> found;
        private String className;

        Visitor(List<String> found) {
            super(Opcodes.ASM9);
            this.found = found;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName,
                          String[] interfaces) {
            className = name.replace('/', '.');
        }

        @Override
        public MethodVisitor visitMethod(int access, final String method, String descriptor, String signature,
                                         String[] exceptions) {
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                    if (isLookup(owner, name)) {
                        found.add(className + "." + method + ": " + owner.replace('/', '.') + "." + name);
                    }
                }
            };
        }
    }
}
