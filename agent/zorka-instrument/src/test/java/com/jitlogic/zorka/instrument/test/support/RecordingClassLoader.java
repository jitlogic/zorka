package com.jitlogic.zorka.instrument.test.support;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Class loader that mirrors the agent in production, where {@code zorka.jar} is on the boot class path: its
 * parent is the bootstrap loader, so only JDK classes (and, on JDK 9+, only those of the bootstrap loader) and the
 * agent's own classes are visible. A request for any other class, such as an application class, is recorded and
 * fails with {@link ClassNotFoundException}.
 *
 * <p>Resolution order: bootstrap (JDK), then agent prefixes (defined by this loader from the test class path), then
 * the test framework prefixes (delegated to the loader of the test), else recorded.</p>
 */
public final class RecordingClassLoader extends URLClassLoader {

    /** Packages of the agent and of what is relocated into it; {@code bsh.} goes away in SWITCH-OVER. */
    static final String[] AGENT_PREFIXES = {"com.jitlogic.zorka.", "org.objectweb.asm.", "org.slf4j.", "bsh."};

    private static final String[] TEST_PREFIXES = {"org.junit.", "junit.", "org.hamcrest."};

    private final ClassLoader testLoader;
    private final Set<String> recorded = Collections.synchronizedSet(new LinkedHashSet<String>());

    public RecordingClassLoader() {
        super(classPathUrls(), null);
        this.testLoader = RecordingClassLoader.class.getClassLoader();
    }

    /** @return names of the classes requested and refused, in request order, each once */
    public List<String> recorded() {
        synchronized (recorded) {
            return new ArrayList<String>(recorded);
        }
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                c = bootstrapClass(name);
            }
            if (c == null && startsWithAny(name, AGENT_PREFIXES)) {
                try {
                    c = findClass(name);
                } catch (ClassNotFoundException e) {
                    recorded.add(name);
                    throw e;
                }
            }
            if (c == null && startsWithAny(name, TEST_PREFIXES)) {
                c = testLoader.loadClass(name);
            }
            if (c == null) {
                recorded.add(name);
                throw new ClassNotFoundException(name);
            }
            if (resolve) {
                resolveClass(c);
            }
            return c;
        }
    }

    private static Class<?> bootstrapClass(String name) {
        try {
            return Class.forName(name, false, null);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    private static boolean startsWithAny(String name, String[] prefixes) {
        for (String p : prefixes) {
            if (name.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    private static URL[] classPathUrls() {
        List<URL> urls = new ArrayList<URL>();
        for (String entry : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
            if (entry.isEmpty()) {
                continue;
            }
            try {
                urls.add(new File(entry).toURI().toURL());
            } catch (MalformedURLException e) {
                throw new IllegalStateException(entry, e);
            }
        }
        return urls.toArray(new URL[0]);
    }
}
