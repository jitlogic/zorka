package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.core.AgentInstance;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;

/**
 * Loads the classes of given packages child first, from the test class path, through the agent's class transformer,
 * as the agent instruments application classes: Module tests then drive real instrumented calls (guards, matchers
 * that read the hierarchy from class bytes, other threads) instead of processor chains. Class bytes stay readable
 * as resources, so the matchers find the supertypes. Anything else comes from the parent.
 *
 * <p>Test code reaches the loaded classes only through JDK types: {@link #call} invokes a public static method.</p>
 */
public final class TransformingLoader extends ClassLoader {

    private final AgentInstance agent;
    private final String[] prefixes;
    private final File first;

    /** @param prefixes package prefixes loaded here, e.g. {@code "io.grpc."} */
    public TransformingLoader(AgentInstance agent, String... prefixes) {
        this(agent, (File) null, prefixes);
    }

    /**
     * @param first    directory of class files that win over the test class path, for fakes of one version of a
     *                 library that the test sources hold in another; may be null
     * @param prefixes package prefixes loaded here
     */
    public TransformingLoader(AgentInstance agent, File first, String... prefixes) {
        super(TransformingLoader.class.getClassLoader());
        this.agent = agent;
        this.first = first;
        this.prefixes = prefixes.clone();
    }

    @Override
    public URL getResource(String name) {
        if (first != null && new File(first, name).isFile()) {
            try {
                return new File(first, name).toURI().toURL();
            } catch (MalformedURLException e) {
                throw new IllegalStateException(e);
            }
        }
        return super.getResource(name);
    }

    private boolean local(String name) {
        for (String p : prefixes) {
            if (name.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (!local(name)) {
            return super.loadClass(name, resolve);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                String internal = name.replace('.', '/');
                byte[] original = bytes(internal + ".class");
                if (original == null) {
                    throw new ClassNotFoundException(name);
                }
                byte[] transformed;
                try {
                    transformed = agent.getClassTransformer().transform(this, internal, null, null, original);
                } catch (java.lang.instrument.IllegalClassFormatException e) {
                    throw new ClassNotFoundException(name, e);
                }
                byte[] b = transformed != null ? transformed : original;
                c = defineClass(name, b, 0, b.length);
            }
            if (resolve) {
                resolveClass(c);
            }
            return c;
        }
    }

    private byte[] bytes(String resource) {
        InputStream is = getResourceAsStream(resource);
        if (is == null) {
            return null;
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + resource, e);
        } finally {
            try {
                is.close();
            } catch (IOException e) {
                // nothing to do
            }
        }
    }

    /**
     * Calls a public static method of a class loaded here; the first method of that name and arity.
     *
     * @return its result; an exception it throws is rethrown as it is (checked ones wrapped)
     */
    public Object call(String className, String method, Object... args) {
        try {
            Class<?> c = loadClass(className);
            for (Method m : c.getMethods()) {
                if (m.getName().equals(method) && m.getParameterTypes().length == args.length) {
                    return m.invoke(null, args);
                }
            }
            throw new IllegalArgumentException("No method " + className + "." + method + "/" + args.length);
        } catch (InvocationTargetException e) {
            Throwable t = e.getCause();
            if (t instanceof RuntimeException) {
                throw (RuntimeException) t;
            }
            if (t instanceof Error) {
                throw (Error) t;
            }
            throw new IllegalStateException(t);
        } catch (ClassNotFoundException | IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
