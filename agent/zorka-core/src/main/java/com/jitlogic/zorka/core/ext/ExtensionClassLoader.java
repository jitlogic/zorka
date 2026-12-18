package com.jitlogic.zorka.core.ext;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.core.ext.policy.JdkPackages;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Collections;
import java.util.Enumeration;

/**
 * Class loader of one Extension: the Extension jar only, over a {@link FilteringParent} that shows the JDK and
 * {@code com.jitlogic.zorka.api.*} and nothing else of the agent or the application. Uses the predicate of the
 * Policy Check ({@link JdkPackages}), so a reference outside the allowlist fails at link time.
 */
public class ExtensionClassLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private final String extensionId;

    /**
     * @param extensionId id of the Extension (for diagnostics)
     * @param jar         URL of the Extension jar
     */
    public ExtensionClassLoader(String extensionId, URL jar) {
        super(new URL[]{jar}, new FilteringParent());
        this.extensionId = extensionId;
    }

    @Override
    public String toString() {
        return "ExtensionClassLoader(" + extensionId + ")";
    }

    /**
     * Parent of every Extension class loader: JDK classes come from the platform loader (ext loader on JDK 8, so
     * {@code java.sql} resolves), {@code com.jitlogic.zorka.api.} classes from the loader of the API, everything
     * else is a {@link ClassNotFoundException}. It has no resources.
     */
    public static final class FilteringParent extends ClassLoader {

        static {
            ClassLoader.registerAsParallelCapable();
        }

        private static final String API_PREFIX = "com.jitlogic.zorka.api.";

        private final ClassLoader jdkLoader = ClassLoader.getSystemClassLoader().getParent();
        private final ClassLoader apiLoader = ModuleCatalog.class.getClassLoader();

        public FilteringParent() {
            super(null);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (JdkPackages.contains(name)) {
                return load(jdkLoader, name);
            }
            if (name.startsWith(API_PREFIX)) {
                return load(apiLoader, name);
            }
            throw new ClassNotFoundException(name);
        }

        private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException {
            return loader != null ? loader.loadClass(name) : Class.forName(name, false, null);
        }

        @Override
        public URL getResource(String name) {
            return null;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            return Collections.emptyEnumeration();
        }
    }
}
