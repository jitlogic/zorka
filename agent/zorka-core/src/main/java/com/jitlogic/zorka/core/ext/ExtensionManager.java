package com.jitlogic.zorka.core.ext;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.common.util.JSONWriter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.ext.policy.PolicyCheck;
import com.jitlogic.zorka.core.ext.policy.PolicyViolation;
import com.jitlogic.zorka.core.util.DaemonThreadFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static com.jitlogic.zorka.core.AgentConfigProps.*;

/**
 * Extensions of an agent instance (one per {@code AgentInstance}, for the life of the JVM): loads the jars listed in
 * {@code extensions} from {@code zorka.ext.dir}, each in its own {@link ExtensionClassLoader} after the Policy
 * Check, and provides their catalogs to the Module Registry after the built-in ones.
 *
 * <p>The monitor of this object is never held while a Module Registry lock is taken.</p>
 */
public class ExtensionManager {

    private static final Logger log = LoggerFactory.getLogger(ExtensionManager.class);

    private final AgentConfig config;
    private final List<ModuleCatalog> builtins;
    private volatile Set<String> builtinIds;

    /** Every Extension ever created, by id (loaders and catalogs live for the JVM). */
    private final Map<String, Extension> known = new LinkedHashMap<String, Extension>();
    /** Ids listed in {@code extensions} at the last start or reload, in order. */
    private final List<String> listed = new ArrayList<String>();
    /** Attached Extensions, in attach order. */
    private final List<Extension> attached = new ArrayList<Extension>();

    private final DaemonThreadFactory stopThreads = new DaemonThreadFactory("ZORKA-ext");

    /**
     * Runs the stops of tripped Extensions, never on an application thread. Its thread is started by
     * {@link #start()} and {@link #reload()} (agent threads), so it carries no thread group or inheritable
     * thread-locals of an application thread; its context class loader is the agent's.
     */
    private final ThreadPoolExecutor stopExecutor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<Runnable>(), r -> {
                Thread t = stopThreads.newThread(r);
                t.setContextClassLoader(ExtensionManager.class.getClassLoader());
                return t;
            });

    /** Stops the Modules of a tripped Extension (set by the agent instance). */
    private volatile Consumer<Extension> stopAction = ext -> { };

    /** Extension manager without built-in catalogs. */
    public ExtensionManager(AgentConfig config) {
        this(config, Collections.<ModuleCatalog>emptyList());
    }

    /**
     * @param builtins built-in catalogs: Extension entries may not take their ids
     */
    public ExtensionManager(AgentConfig config, List<ModuleCatalog> builtins) {
        this.config = config;
        this.builtins = Collections.unmodifiableList(new ArrayList<ModuleCatalog>(builtins));
    }

    /** Loads the Extensions listed in {@code extensions}. */
    public synchronized void start() {
        stopExecutor.prestartCoreThread();
        load();
    }

    /**
     * Re-reads {@code extensions} (called after the old Module Registry stopped, before the new one is built):
     * newly listed ids load (refused ones are retried), ids no longer listed are disabled and their catalogs
     * withheld, re-listed ids reuse their class loader; tripped Extensions are loaded again and the counters of
     * every Extension (attached ones too) are reset. A changed jar is not detected. Before any start it is a start.
     */
    public synchronized void reload() {
        stopExecutor.prestartCoreThread();
        load();
        for (Extension ext : known.values()) {
            if (ext.isAttached()) {
                ext.reset();
                ext.setErrorLimit(errorLimit());
                ext.setStatus(ExtensionStatus.LOADED, null);
            } else if (!listed.contains(ext.id())) {
                ext.reset();
                ext.setStatus(ExtensionStatus.DISABLED, "not in " + nameOf(EXTENSIONS_PROP));
            }
        }
    }

    private void load() {
        listed.clear();
        for (String id : config.listCfg(EXTENSIONS_PROP)) {
            Extension ext = known.get(id);
            if (ext != null && ext.isAttached()) {
                log.warn("Extension {} is attached: its listing in '{}' is ignored.", id, nameOf(EXTENSIONS_PROP));
            } else if (!listed.contains(id)) {
                listed.add(id);
            }
        }

        Scan scan = listed.isEmpty() ? null : scan();

        for (String id : listed) {
            Extension ext = known.get(id);
            if (ext == null) {
                ext = new Extension(id, false, this);
                known.put(id, ext);
            }
            ext.reset();
            ext.setErrorLimit(errorLimit());
            load(ext, scan);
        }
    }

    /** @return the name of the key to show in messages */
    String nameOf(String key) {
        return config.nameOf(key);
    }

    private long errorLimit() {
        return config.longCfg(EXT_ERROR_LIMIT_PROP, EXT_ERROR_LIMIT_DVAL);
    }

    /** Sets what stops the Modules of a tripped Extension (the agent instance stops them in its current registry). */
    public void setStopAction(Consumer<Extension> stopAction) {
        this.stopAction = stopAction;
    }

    /** Called once per trip, on the thread that tripped it: submits the stop and returns at once. */
    void stopTripped(final Extension ext, final CountDownLatch done) {
        try {
            stopExecutor.execute(() -> {
                try {
                    stopAction.accept(ext);
                } catch (Throwable e) {
                    log.error("Error stopping tripped extension " + ext.id(), e);
                } finally {
                    done.countDown();
                }
            });
        } catch (RuntimeException e) {
            log.error("Cannot stop tripped extension " + ext.id(), e);
            done.countDown();
        }
    }

    /** @return the directory scanned for Extension jars; null without a home directory and {@code zorka.ext.dir} */
    public File extDir() {
        String dir = config.stringCfg(EXT_DIR_PROP, null);
        File inHome = config.homeFile(EXT_DIR_DVAL);
        // Without a home directory an empty value counts as not set: an empty path would be the working directory.
        return dir != null && (inHome != null || !dir.isEmpty()) ? new File(dir) : inHome;
    }

    /** Jars found in the Extension directory. */
    private static class Scan {
        final Map<String, List<ExtensionManifest>> byId = new LinkedHashMap<String, List<ExtensionManifest>>();
        final Map<File, String> unreadable = new LinkedHashMap<File, String>();
    }

    /** @return the jars of the listed Extensions; null when there is no directory to look in */
    private Scan scan() {
        File dir = extDir();
        if (dir == null) {
            config.missingDir(EXTENSIONS_PROP, EXT_DIR_PROP);
            return null;
        }
        Scan scan = new Scan();
        File[] jars = dir.listFiles((d, n) -> n.endsWith(".jar"));
        if (jars == null) {
            log.warn("Extension directory {} cannot be read.", dir);
            return scan;
        }
        Arrays.sort(jars);
        for (File jar : jars) {
            ExtensionManifest mf;
            try {
                mf = ExtensionManifest.read(jar);
            } catch (IOException e) {
                log.warn("Cannot read jar {}: {}", jar, e.toString());
                scan.unreadable.put(jar, e.toString());
                continue;
            }
            if (mf.id() == null) {
                log.info("Jar {} has no {}: ignored.", jar, ExtensionManifest.ID);
                continue;
            }
            if (!listed.contains(mf.id())) {
                log.info("Extension {} ({}) is not listed in '{}': ignored.", mf.id(), jar, nameOf(EXTENSIONS_PROP));
                continue;
            }
            List<ExtensionManifest> lst = scan.byId.get(mf.id());
            if (lst == null) {
                lst = new ArrayList<ExtensionManifest>();
                scan.byId.put(mf.id(), lst);
            }
            lst.add(mf);
        }
        return scan;
    }

    private void load(Extension ext, Scan scan) {
        String id = ext.id();

        if (ext.classLoader() != null) {
            // Loaded once in this JVM: the loader and catalog are reused, a failed catalog is not retried.
            if (ext.catalog() != null) {
                ext.setStatus(ExtensionStatus.LOADED, null);
            } else {
                disable(ext, ext.loadFailure(), null);
            }
            return;
        }

        if (scan == null) {
            // Without the line and the count of refuse(): one message has said it for all of them.
            ext.setStatus(ExtensionStatus.REFUSED, "no Extension directory: set " + nameOf(EXT_DIR_PROP));
            return;
        }

        List<ExtensionManifest> found = scan.byId.get(id);
        if (found == null) {
            refuse(ext, missingReason(id, scan));
            return;
        }
        if (found.size() > 1) {
            StringBuilder sb = new StringBuilder("duplicate " + ExtensionManifest.ID + " in");
            for (ExtensionManifest mf : found) {
                sb.append(' ').append(mf.jar().getName());
            }
            refuse(ext, sb.toString());
            return;
        }

        ExtensionManifest mf = found.get(0);
        ext.setVersion(mf.version());
        String problem = mf.problem();
        if (problem != null) {
            refuse(ext, problem + " in " + mf.jar().getName());
            return;
        }

        if (!checkPolicy(ext, mf)) {
            return;
        }

        ExtensionClassLoader loader;
        try {
            loader = new ExtensionClassLoader(id, mf.jar().toURI().toURL());
        } catch (IOException e) {
            refuse(ext, "unreadable jar " + mf.jar().getName() + ": " + e);
            return;
        }
        ext.setClassLoader(loader);

        ModuleCatalog catalog;
        try {
            catalog = newCatalog(mf.catalog(), loader);
            ext.setCatalog(new ExtensionCatalog(ext, catalog, this::builtinIds));
        } catch (InvocationTargetException e) {
            disable(ext, "catalog " + mf.catalog() + " failed: " + e.getCause(), e.getCause());
            return;
        } catch (Throwable e) {
            disable(ext, "catalog " + mf.catalog() + " failed: " + e, e);
            return;
        }

        ext.setStatus(ExtensionStatus.LOADED, null);
        log.info("Extension {} {} loaded from {}.", id, mf.version(), mf.jar());
    }

    private static ModuleCatalog newCatalog(String className, ClassLoader loader) throws Exception {
        Class<?> c = Class.forName(className, true, loader);
        if (!ModuleCatalog.class.isAssignableFrom(c)) {
            throw new IllegalStateException("not a " + ModuleCatalog.class.getName());
        }
        Constructor<?> ctor;
        try {
            ctor = c.getConstructor();
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("no public no-arg constructor");
        }
        if (Modifier.isAbstract(c.getModifiers())) {
            throw new IllegalStateException("abstract class");
        }
        return (ModuleCatalog) ctor.newInstance();
    }

    private static String missingReason(String id, Scan scan) {
        for (Map.Entry<File, String> e : scan.unreadable.entrySet()) {
            String name = e.getKey().getName();
            if (name.equals(id + ".jar") || name.startsWith(id + "-")) {
                return "unreadable jar " + name + ": " + e.getValue();
            }
        }
        return "no jar with " + ExtensionManifest.ID + " " + id;
    }

    /** @return true when loading goes on */
    private boolean checkPolicy(Extension ext, ExtensionManifest mf) {
        String id = ext.id();
        String key = EXT_POLICY_PREFIX + id + EXT_POLICY_SUFFIX;
        String policy = config.stringCfg(key, EXT_POLICY_STRICT).trim();
        if (!EXT_POLICY_STRICT.equals(policy) && !EXT_POLICY_WARN.equals(policy)) {
            log.warn("Invalid '{}' value '{}': using {}.", nameOf(key), policy, EXT_POLICY_STRICT);
            policy = EXT_POLICY_STRICT;
        }

        List<PolicyViolation> violations;
        try {
            violations = PolicyCheck.extensionPolicy().checkJar(mf.jar());
        } catch (IOException e) {
            refuse(ext, "unreadable jar " + mf.jar().getName() + ": " + e);
            return false;
        }
        if (violations.isEmpty()) {
            return true;
        }
        boolean strict = EXT_POLICY_STRICT.equals(policy);
        for (PolicyViolation v : violations) {
            if (strict) {
                log.error("Extension {}: policy violation: {}", id, v);
            } else {
                log.warn("Extension {}: policy violation: {}", id, v);
            }
        }
        if (strict) {
            refuse(ext, violations.size() + " policy violation(s)");
            return false;
        }
        return true;
    }

    private void refuse(Extension ext, String reason) {
        ext.setStatus(ExtensionStatus.REFUSED, reason);
        log.error("Extension {} refused: {}", ext.id(), reason);
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
        ext.configError();
    }

    private void disable(Extension ext, String reason, Throwable e) {
        ext.setLoadFailure(reason);
        ext.setStatus(ExtensionStatus.DISABLED, reason);
        log.error("Extension {} disabled: {}", ext.id(), reason, e);
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
        ext.configError();
    }

    /**
     * Registers a catalog from the class path as a loaded Extension: no jar, class loader or Policy Check.
     *
     * @throws IllegalStateException when the id is taken
     */
    public synchronized Extension attach(String id, String version, ModuleCatalog catalog) {
        if (known.containsKey(id)) {
            throw new IllegalStateException("Extension " + id + " already exists");
        }
        Extension ext = new Extension(id, true, this);
        ext.setVersion(version);
        ext.setErrorLimit(errorLimit());
        ext.setCatalog(new ExtensionCatalog(ext, catalog, this::builtinIds));
        ext.setStatus(ExtensionStatus.LOADED, null);
        known.put(id, ext);
        attached.add(ext);
        return ext;
    }

    /** @return catalogs of loaded Extensions: listed ones in {@code extensions} order, then attached ones */
    public synchronized List<ModuleCatalog> catalogs() {
        List<ModuleCatalog> rslt = new ArrayList<ModuleCatalog>();
        for (Extension ext : extensions()) {
            if (ext.status() == ExtensionStatus.LOADED && ext.catalog() != null) {
                rslt.add(ext.catalog());
            }
        }
        return rslt;
    }

    /** @return listed Extensions in {@code extensions} order, then attached ones in attach order */
    public synchronized List<Extension> extensions() {
        List<Extension> rslt = new ArrayList<Extension>();
        for (String id : listed) {
            Extension ext = known.get(id);
            if (ext != null && !ext.isAttached()) {
                rslt.add(ext);
            }
        }
        rslt.addAll(attached);
        return rslt;
    }

    /** @return the Extension of this id (listed, attached, or listed before and now disabled), or null */
    public synchronized Extension extension(String id) {
        return known.get(id);
    }

    /**
     * @return JSON array of the listed Extensions in {@code extensions} order, then attached ones: {@code id},
     * {@code version}, {@code status}, {@code errors}, {@code configErrors}, {@code reason} (version and reason
     * omitted when unknown or empty)
     */
    @ZabbixKey("zorka.extensions")
    public String extensionsJson() {
        List<Map<String, Object>> rslt = new ArrayList<Map<String, Object>>();
        for (Extension ext : extensions()) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", ext.id());
            if (ext.version() != null) {
                m.put("version", ext.version());
            }
            m.put("status", ext.status() != null ? ext.status().text() : "");
            m.put("errors", ext.errors());
            m.put("configErrors", ext.configErrors());
            if (ext.reason() != null && !ext.reason().isEmpty()) {
                m.put("reason", ext.reason());
            }
            rslt.add(m);
        }
        return new JSONWriter().write(rslt);
    }

    /** @return ids of built-in Modules; a catalog that throws is skipped (the registry reports it) */
    private Set<String> builtinIds() {
        Set<String> ids = builtinIds;
        if (ids == null) {
            ids = new HashSet<String>();
            for (ModuleCatalog c : builtins) {
                try {
                    for (ModuleCatalog.Entry e : c.entries()) {
                        ids.add(e.id());
                    }
                } catch (Throwable e) {
                    // Counted by the Module Registry.
                }
            }
            builtinIds = ids;
        }
        return ids;
    }
}
