package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.api.AnnotatedMethod;
import com.jitlogic.zorka.api.AnnotationHandler;
import com.jitlogic.zorka.core.util.WeakIdentityKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * One registration of an {@link AnnotationHandler}: the definitions it gave for the methods of each class, kept while
 * the class loader exists. A retransformation reuses them, so that the ids of their {@link SpyContext}s, which the
 * instrumented code holds, stay valid. An empty result is kept too: the handler runs, and fails, once per class.
 *
 * <p>The handler is never called under a lock: it may take locks of its own (declaring metrics does).
 */
final class AnnotationDefinitions implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AnnotationDefinitions.class);

    /** Stands for the bootstrap class loader, which is null. */
    private static final Object BOOTSTRAP = new Object();

    private final SpyClassTransformer transformer;
    private final AnnotationHandler handler;

    /** Start of the descriptors of the package's annotations, as text and as it is in a class file. */
    private final String descPrefix;
    private final byte[] descBytes;

    /** Class loader to class name to method (name and descriptor) to definitions. Nothing here refers to a loader. */
    private final ConcurrentMap<WeakIdentityKey, ConcurrentMap<String, Map<String, List<SpyDefinition>>>> loaders =
            new ConcurrentHashMap<WeakIdentityKey, ConcurrentMap<String, Map<String, List<SpyDefinition>>>>();

    /** Gets the keys of {@link #loaders} whose loaders were collected. */
    private final ReferenceQueue<Object> collected = new ReferenceQueue<Object>();

    private volatile boolean closed;

    AnnotationDefinitions(SpyClassTransformer transformer, String annotationPackage, AnnotationHandler handler) {
        if (annotationPackage == null || annotationPackage.isEmpty()) {
            throw new IllegalArgumentException("Annotation package must not be null or empty.");
        }
        if (handler == null) {
            throw new NullPointerException("handler");
        }
        this.transformer = transformer;
        this.handler = handler;
        this.descPrefix = "L" + annotationPackage.replace('.', '/') + "/";
        this.descBytes = descPrefix.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Definitions for a class about to be transformed, by method name and descriptor. The caller must call
     * {@link #transformed} with them when it has registered their contexts.
     */
    Map<String, List<SpyDefinition>> definitions(ClassLoader classLoader, String className, byte[] classBytes) {
        if (closed || !contains(classBytes, descBytes)) {
            return Collections.emptyMap();
        }

        Object loader = classLoader != null ? classLoader : BOOTSTRAP;
        ConcurrentMap<String, Map<String, List<SpyDefinition>>> classes = loaders.get(new WeakIdentityKey(loader, null));
        if (classes == null) {
            classes = new ConcurrentHashMap<String, Map<String, List<SpyDefinition>>>();
            ConcurrentMap<String, Map<String, List<SpyDefinition>>> other =
                    loaders.putIfAbsent(new WeakIdentityKey(loader, collected), classes);
            if (other != null) {
                classes = other;
            }
        }

        Map<String, List<SpyDefinition>> defs = classes.get(className);
        if (defs == null) {
            defs = askHandler(className, classBytes);
            Map<String, List<SpyDefinition>> other = classes.putIfAbsent(className, defs);
            if (other != null) {
                defs = other;
            }
        }
        return defs;
    }

    /**
     * Ends a use of {@link #definitions}: when the registration was closed meanwhile, the contexts registered since
     * would stay for good.
     */
    void transformed(Map<String, List<SpyDefinition>> defs) {
        if (closed && !defs.isEmpty()) {
            transformer.removeContexts(all(Collections.singleton(defs)));
        }
    }

    /** @return true when the text occurs somewhere in the bytes */
    static boolean contains(byte[] bytes, byte[] text) {
        byte first = text[0];
        int last = bytes.length - text.length;
        for (int i = 0; i <= last; i++) {
            if (bytes[i] == first) {
                int n = 1;
                while (n < text.length && bytes[i + n] == text[n]) {
                    n++;
                }
                if (n == text.length) {
                    return true;
                }
            }
        }
        return false;
    }

    private Map<String, List<SpyDefinition>> askHandler(String className, byte[] classBytes) {
        try {
            Map<String, List<SpyDefinition>> defs = new HashMap<String, List<SpyDefinition>>();
            for (AnnotatedMethod method : AnnotationReader.read(className, classBytes, descPrefix)) {
                List<com.jitlogic.zorka.api.SpyDefinition> returned = handler.instrument(method);
                if (returned == null || returned.isEmpty()) {
                    continue;
                }
                List<SpyDefinition> copies = new ArrayList<SpyDefinition>(returned.size());
                for (com.jitlogic.zorka.api.SpyDefinition sdef : returned) {
                    copies.add(SpyDefinition.forOneMethod(sdef));
                }
                defs.put(method.methodName() + method.descriptor(), copies);
            }
            return defs;
        } catch (Throwable e) {
            log.error("Annotations of class " + className + " are ignored, their handler failed: " + e);
            return Collections.emptyMap();
        }
    }

    /** Drops the definitions, and their contexts, of class loaders that were collected. */
    void removeCollected() {
        Reference<?> key = collected.poll();
        if (key == null) {
            return;
        }
        List<Map<String, List<SpyDefinition>>> classes = new ArrayList<Map<String, List<SpyDefinition>>>();
        for (; key != null; key = collected.poll()) {
            Map<String, Map<String, List<SpyDefinition>>> removed = loaders.remove(key);
            if (removed != null) {
                classes.addAll(removed.values());
            }
        }
        transformer.removeContexts(all(classes));
    }

    /**
     * Ends the registration. Instrumented code stays as it is: the submitter ignores ids without a context.
     */
    @Override
    public void close() {
        closed = true; // first: see transformed()
        transformer.removeAnnotationDefinitions(this);
        List<Map<String, List<SpyDefinition>>> classes = new ArrayList<Map<String, List<SpyDefinition>>>();
        for (Map<String, Map<String, List<SpyDefinition>>> c : loaders.values()) {
            classes.addAll(c.values());
        }
        loaders.clear();
        transformer.removeContexts(all(classes));
    }

    private static Set<SpyDefinition> all(Collection<Map<String, List<SpyDefinition>>> classes) {
        Set<SpyDefinition> ret = Collections.newSetFromMap(new IdentityHashMap<SpyDefinition, Boolean>());
        for (Map<String, List<SpyDefinition>> methods : classes) {
            for (List<SpyDefinition> defs : methods.values()) {
                ret.addAll(defs);
            }
        }
        return ret;
    }
}
