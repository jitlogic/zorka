package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.AnnotatedMethod;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.SpyClassTransformer;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.test.spy.support.AnnotatedFixture;
import com.jitlogic.zorka.core.test.spy.support.ann.Mark;
import com.jitlogic.zorka.core.test.support.CoreTestUtil;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Class files pushed through the agent's transformer, and what handlers and Probes saw. */
public abstract class AnnotationTestBase extends ZorkaFixture {

    protected static final String PKG = Mark.class.getPackage().getName();
    protected static final String FIX = AnnotatedFixture.class.getName();

    protected final List<AnnotatedMethod> seen = Collections.synchronizedList(new ArrayList<AnnotatedMethod>());
    protected final List<String> events = Collections.synchronizedList(new ArrayList<String>());

    /** A class loader that defines classes from given bytes. */
    protected static class Loader extends ClassLoader {
        Loader() {
            super(AnnotationTestBase.class.getClassLoader());
        }

        Class<?> define(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> own = findLoadedClass(name);
            return own != null ? own : super.loadClass(name, resolve);
        }
    }

    protected static byte[] classFile(String className) throws Exception {
        return CoreTestUtil.readResource(className.replace('.', '/') + ".class");
    }

    /** @return the transformed class file, or null when the transformer left it alone */
    protected byte[] transform(ClassLoader loader, String className, byte[] classFile) throws Exception {
        return transform(spyTransformer, loader, className, classFile);
    }

    /** A retransformation of a loaded class, for which the JVM offers these bytes. */
    protected byte[] retransform(Class<?> clazz, byte[] offered) throws Exception {
        return spyTransformer.transform(clazz.getClassLoader(), clazz.getName().replace('.', '/'), clazz, null, offered);
    }

    protected static byte[] transform(SpyClassTransformer transformer, ClassLoader loader, String className,
                                      byte[] classFile) throws Exception {
        return transformer.transform(loader, className.replace('.', '/'), null, null, classFile);
    }

    /** Loads the instrumented fixture and creates an object of its concrete class. */
    protected Object newFixture(Loader loader) throws Exception {
        byte[] transformed = transform(loader, FIX, classFile(FIX));
        loader.define(FIX, transformed != null ? transformed : classFile(FIX));
        String impl = AnnotatedFixture.Impl.class.getName();
        return loader.define(impl, classFile(impl)).getConstructor().newInstance();
    }

    protected SpyProcessor event(String event) {
        return rec -> {
            events.add(event);
            return rec;
        };
    }

    protected AnnotatedMethod method(String name) {
        for (AnnotatedMethod m : seen) {
            if (m.methodName().equals(name)) {
                return m;
            }
        }
        throw new AssertionError("no method " + name + " in " + seen);
    }

    /** Ids of the contexts of the fixture class. */
    protected List<Integer> contexts() throws Exception {
        List<Integer> ids = new ArrayList<Integer>();
        for (Map.Entry<Integer, SpyContext> e : ctxById().entrySet()) {
            if (e.getValue().getClassName().equals(FIX)) {
                ids.add(e.getKey());
            }
        }
        Collections.sort(ids);
        return ids;
    }

    protected Map<Integer, SpyContext> ctxById() throws Exception {
        return CoreTestUtil.getField(spyTransformer, "ctxById");
    }

    protected Map<SpyContext, SpyContext> ctxInstances() throws Exception {
        return CoreTestUtil.getField(spyTransformer, "ctxInstances");
    }
}
