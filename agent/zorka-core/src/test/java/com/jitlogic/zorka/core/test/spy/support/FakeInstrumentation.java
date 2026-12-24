package com.jitlogic.zorka.core.test.spy.support;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * An {@code Instrumentation} that a test drives, for {@code RealSpyRetransformer}: the loaded classes are those of
 * {@link #loaded}, and a retransform pushes the class file through {@link #transformer}. Uses no JUnit class.
 */
public class FakeInstrumentation implements InvocationHandler {

    public final List<Class<?>> loaded = new CopyOnWriteArrayList<Class<?>>();

    /** Names of the retransformed classes, in the order of the retransforms. */
    public final BlockingQueue<String> retransformed = new LinkedBlockingQueue<String>();

    /** Run once, at the next {@code getAllLoadedClasses()}; may be null. */
    public volatile Runnable onNextScan;

    public volatile ClassFileTransformer transformer;

    public final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
        FakeInstrumentation.class.getClassLoader(), new Class<?>[] { Instrumentation.class }, this);

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        switch (method.getName()) {
            case "isRetransformClassesSupported":
            case "isModifiableClass":
                return true;
            case "getAllLoadedClasses":
                Runnable action = onNextScan;
                onNextScan = null;
                if (action != null) {
                    action.run();
                }
                return loaded.toArray(new Class<?>[0]);
            case "retransformClasses":
                for (Class<?> c : (Class<?>[]) args[0]) {
                    String name = c.getName().replace('.', '/');
                    transformer.transform(c.getClassLoader(), name, c, null, classFile(c.getClassLoader(), name));
                    retransformed.add(c.getName());
                }
                return null;
            default:
                throw new UnsupportedOperationException(method.getName());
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
