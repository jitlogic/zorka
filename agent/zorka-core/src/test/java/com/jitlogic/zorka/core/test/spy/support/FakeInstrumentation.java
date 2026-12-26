package com.jitlogic.zorka.core.test.spy.support;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * An {@code Instrumentation} that a test drives: the loaded classes are those of {@link #loaded}, and a retransform
 * pushes the class file through {@link #transformer}; without one it is only recorded. Uses no JUnit class.
 */
public class FakeInstrumentation implements InvocationHandler {

    public final List<Class<?>> loaded = new CopyOnWriteArrayList<Class<?>>();

    /** Names of the retransformed classes, in the order of the retransforms. */
    public final BlockingQueue<String> retransformed = new LinkedBlockingQueue<String>();

    /** Every call of {@code retransformClasses} with its classes, calls with a refused class included. */
    public final List<List<Class<?>>> retransformCalls = new CopyOnWriteArrayList<List<Class<?>>>();

    /** Classes for which {@code isModifiableClass} is false. */
    public final Set<Class<?>> unmodifiable = ConcurrentHashMap.newKeySet();

    /** Classes {@code isModifiableClass} was asked for. */
    public final List<Class<?>> askedModifiable = new CopyOnWriteArrayList<Class<?>>();

    /** A {@code retransformClasses} with one of them throws before any class is changed, as the JVM promises. */
    public final Set<Class<?>> refused = ConcurrentHashMap.newKeySet();

    /** Transformers registered as able to retransform. */
    public final List<ClassFileTransformer> transformers = new CopyOnWriteArrayList<ClassFileTransformer>();

    /** Arguments of the {@code redefineModule} calls. */
    public final List<Object[]> redefinedModules = new CopyOnWriteArrayList<Object[]>();

    /** Told the method name at each {@code addTransformer} and {@code redefineModule}; may be null. */
    public volatile Consumer<String> listener;

    /** Run once, at the next {@code getAllLoadedClasses()}; may be null. */
    public volatile Runnable onNextScan;

    public volatile ClassFileTransformer transformer;

    public final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
        FakeInstrumentation.class.getClassLoader(), new Class<?>[] { Instrumentation.class }, this);

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        switch (method.getName()) {
            case "isRetransformClassesSupported":
                return true;
            case "isModifiableClass":
                askedModifiable.add((Class<?>) args[0]);
                return !unmodifiable.contains(args[0]);
            case "addTransformer":
                if (args.length != 2 || !Boolean.TRUE.equals(args[1])) {
                    throw new IllegalArgumentException("a transformer that cannot retransform");
                }
                transformers.add((ClassFileTransformer) args[0]);
                tell(method);
                return null;
            case "removeTransformer":
                return transformers.remove(args[0]);
            case "redefineModule":
                redefinedModules.add(args);
                tell(method);
                return null;
            case "getAllLoadedClasses":
                Runnable action = onNextScan;
                onNextScan = null;
                if (action != null) {
                    action.run();
                }
                return loaded.toArray(new Class<?>[0]);
            case "retransformClasses":
                List<Class<?>> classes = Arrays.asList(((Class<?>[]) args[0]).clone());
                retransformCalls.add(classes);
                for (Class<?> c : classes) {
                    if (refused.contains(c)) {
                        throw new UnsupportedOperationException("refused: " + c.getName());
                    }
                }
                for (Class<?> c : classes) {
                    if (transformer != null) {
                        String name = c.getName().replace('.', '/');
                        transformer.transform(c.getClassLoader(), name, c, null, classFile(c.getClassLoader(), name));
                    }
                    retransformed.add(c.getName());
                }
                return null;
            default:
                throw new UnsupportedOperationException(method.getName());
        }
    }

    private void tell(Method method) {
        Consumer<String> l = listener;
        if (l != null) {
            l.accept(method.getName());
        }
    }

    private static byte[] classFile(ClassLoader loader, String name) throws Exception {
        try (InputStream in = loader.getResourceAsStream(name + ".class")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
