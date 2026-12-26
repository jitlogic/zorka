/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.api.AnnotationHandler;
import com.jitlogic.zorka.common.stats.MethodCallStatistic;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfigProps;
import com.jitlogic.zorka.core.mod.ModuleManager;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.security.ProtectionDomain;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * This is main class transformer installed in JVM by Zorka agent (see premain() method).
 *
 * @author rafal.lewczuk@jitlogic.com
 */
public class SpyClassTransformer implements ClassFileTransformer {

    /**
     * Logger
     */
    private final Logger log = LoggerFactory.getLogger(this.getClass());

    /**
     * All spy defs configured, in registration order. Copy-on-write: a published map is never modified, add() and
     * remove() replace it while holding this, so class loading threads iterate it without a lock.
     */
    private volatile Map<String, SpyDefinition> sdefs = new LinkedHashMap<String, SpyDefinition>();


    /** Handlers of annotated classes, in registration order. Copy-on-write, as {@link #sdefs}. */
    private volatile List<AnnotationDefinitions> annotationDefs = Collections.emptyList();

    /** Empty in the Standalone Agent. */
    private final OriginalClassFiles originalClassFiles = new OriginalClassFiles();


    /**
     * SpyContext counter.
     */
    private int nextId = 1;

    /**
     * Map of spy contexts (by ID)
     */
    private Map<Integer, SpyContext> ctxById = new ConcurrentHashMap<Integer, SpyContext>();

    /**
     * Map of spy contexts (by instance)
     */
    private Map<SpyContext, SpyContext> ctxInstances = new HashMap<SpyContext, SpyContext>();

    private ThreadLocal<Boolean> transformLock = new ThreadLocal<Boolean>();

    private ThreadLocal<Set<String>> currentTransformsTL = new ThreadLocal<Set<String>>() {
        @Override
        public Set<String> initialValue() {
            return new HashSet<String>();
        }
    };

    private SpyClassResolver resolver;

    private SymbolRegistry symbolRegistry;

    private SpyRetransformer retransformer;

    private boolean computeFrames;

    private boolean expandedFrames;

    private volatile ModuleManager moduleManager;

    /** Names of the classes being defined that were transformed during a Module start; null between starts. */
    private volatile Set<String> recorded;

    /** {@link #sdefs} at the begin of the Module start: copy-on-write makes it a snapshot. */
    private Map<String, SpyDefinition> startSdefs;

    /**
     * Reference to tracer instance.
     */
    private Tracer tracer;

    private boolean useCustomResolver = true;

    private MethodCallStatistic tracerLookups, classesProcessed, classesTransformed, spyLookups, nullsEncountered;

    private boolean dumpEnabled = false;
    private List<Pattern> dumpFilters = new ArrayList<Pattern>();
    private File dumpDir;

    /**
     * Creates new spy class transformer
     *
     * @param tracer reference to tracer engine object
     */
    public SpyClassTransformer(SymbolRegistry symbolRegistry, Tracer tracer, ZorkaConfig config,
                               MethodCallStatistics statistics, SpyRetransformer retransformer) {
        this.symbolRegistry = symbolRegistry;
        this.tracer = tracer;
        this.computeFrames = config.boolCfg("zorka.spy.compute.frames", true);
        this.useCustomResolver = config.boolCfg("zorka.spy.custom.resolver", true);
        this.retransformer = retransformer;
        this.expandedFrames = config.boolCfg("zorka.spy.expanded.frames", false);

        // Resolver also reads class hierarchy for matchers, so it exists even if the custom class writer is off.
        this.resolver = new SpyClassResolver(statistics);
        SpyClassResolver.setInstance(resolver);

        this.spyLookups = statistics.getMethodCallStatistic("SpyLookups");
        this.tracerLookups = statistics.getMethodCallStatistic("TracerLookups");
        this.classesProcessed = statistics.getMethodCallStatistic("ClassesProcessed");
        this.nullsEncountered = statistics.getMethodCallStatistic("SpyNullsEncountered");
        this.classesTransformed = statistics.getMethodCallStatistic("ClassesTransformed");

        List<String> df = config.listCfg("spy.dump");
        if (df.size() > 0) {
            dumpDir = dumpDir(config);
        }
        if (dumpDir != null) {
            dumpEnabled = true;
            log.info("Enabling bytecode dump for: " + df);
            for (String d : df) {
                dumpFilters.add(Pattern.compile(d
                        .replace(".", "\\.")
                        .replace("**", ".+")
                        .replace("*", "[^\\.]*")));
            }
        }

        if (!computeFrames) {
            log.info("Disabling COMPUTE_FRAMES. Remeber to add -XX:-UseSplitVerifier JVM option in JDK7 or -noverify in JDK8.");
        }
    }


    /** @return where {@code spy.dump} writes; null when there is neither a home directory nor {@code spy.dump.dir} */
    private static File dumpDir(ZorkaConfig config) {
        File dir = config.homeFile("dump");
        if (dir == null) {
            String path = config.stringCfg(AgentConfigProps.SPY_DUMP_DIR_PROP, "");
            if (path.isEmpty()) {
                config.missingDir("spy.dump", AgentConfigProps.SPY_DUMP_DIR_PROP);
            } else {
                dir = new File(path);
            }
        }
        return dir;
    }


    /**
     * Returns resolver used to read class hierarchy and annotations from class bytes.
     */
    public SpyClassResolver getResolver() {
        return resolver;
    }


    /** Class files that the annotation handlers read instead of the bytes that the JVM offers. */
    public OriginalClassFiles getOriginalClassFiles() {
        return originalClassFiles;
    }


    /**
     * Returns loader to read class bytes through: the loader of a class, or a loader above the application ones
     * for classes of the bootstrap loader.
     */
    static ClassLoader effectiveLoader(ClassLoader classLoader) {
        return classLoader != null ? classLoader : ClassLoader.getSystemClassLoader().getParent();
    }


    /**
     * Returns context by its ID
     */
    public SpyContext getContext(int id) {
        return ctxById.get(id);
    }


    /**
     * Looks up for a spy context with the same configuration. If there is one, it will be returned.
     * If there is none, supplied context will be registered and will have an  ID assigned.
     *
     * @param keyCtx sample (possibly unregistered) context
     * @return registered context
     *         <p/>
     *         TODO get rid of this crap, use strings to find already created contexts for a method
     *         TODO BUG one context ID refers only to one sdef, so using multiple sdefs on a single method will result errors (submitting data from all probes only to first one)
     */
    public SpyContext lookup(SpyContext keyCtx) {
        synchronized (this) { // TODO get rid of synchronized, use
            SpyContext ctx = ctxInstances.get(keyCtx);
            if (ctx == null) {
                ctx = keyCtx;
                ctx.setId(nextId++);
                ctxInstances.put(ctx, ctx);
                ctxById.put(ctx.getId(), ctx);
                log.info("NEW: SpyContext: id=" + ctx.getId() + ", name=" + ctx.getSpyDefinition().getName() + ", code="
                    + ctx.getClassName() + "." + ctx.getMethodName() + "()");
            }
            return ctx;
        }
    }


    /**
     * Adds sdef configuration to transformer. For all subsequent classes pushed through transformer,
     * it will look if this sdef matches and possibly instrument methods according to sdef.
     *
     * @param sdef spy definition
     * @return
     */
    public synchronized SpyDefinition add(SpyDefinition sdef) {
        SpyDefinition osdef = sdefs.get(sdef.getName());

        log.info((osdef == null ? "Adding " : "Replacing ") + sdef.getName() + " spy definition.");

        boolean shouldRetransform = osdef != null && !osdef.sameProbes(sdef) && !retransformer.isEnabled();

        if (shouldRetransform) {
            log.warn("Cannot overwrite spy definition '" + osdef.getName()
                    + "' because probes have changed and retransform is not possible.");
            return null;
        }

        Map<String, SpyDefinition> changed = new LinkedHashMap<String, SpyDefinition>(sdefs);
        changed.put(sdef.getName(), sdef);
        sdefs = changed;

        if (retransformer.isEnabled() && (osdef == null || !osdef.sameProbes(sdef))) {
            retransformer.retransform(osdef != null ? osdef.getMatcherSet() : null, sdef.getMatcherSet(), true);
        } else {
            log.info("Probes didn't change for " + sdef.getName() + ". Retransform not needed.");
        }

        if (osdef != null) {
            // SpyContext.hashCode depends on its (mutable) definition: take the contexts out of ctxInstances while
            // their stored hash still matches, re-point them, and put them back under the new hash. putIfAbsent: a
            // synchronous retransform above may already have registered a context for sdef and the same method.
            List<SpyContext> repointed = new ArrayList<SpyContext>();
            for (Iterator<SpyContext> it = ctxInstances.values().iterator(); it.hasNext(); ) {
                SpyContext ctx = it.next();
                if (ctx.getSpyDefinition() == osdef) {
                    it.remove();
                    repointed.add(ctx);
                }
            }
            for (SpyContext ctx : repointed) {
                ctx.setSpyDefinition(sdef);
                ctxInstances.putIfAbsent(ctx, ctx);
            }
        }

        return sdef;
    }


    public synchronized void remove(String sdefName) {
        SpyDefinition sdef = sdefs.get(sdefName);
        if (sdef != null) {
            remove(sdef);
        }
    }


    public synchronized void remove(SpyDefinition sdef) {
        if (sdefs.get(sdef.getName()) == sdef) {
            log.info("Removing spy definition: " + sdef.getName());

            Map<String, SpyDefinition> changed = new LinkedHashMap<String, SpyDefinition>(sdefs);
            changed.remove(sdef.getName());
            sdefs = changed;

            // Only the contexts of the removed definition. Iterator removal, not remove(key): SpyContext.hashCode
            // depends on its (mutable) definition, which add() may have re-pointed while it sits as a key.
            ctxById.values().removeIf(ctx -> ctx.getSpyDefinition() == sdef);
            ctxInstances.values().removeIf(ctx -> ctx.getSpyDefinition() == sdef);

            if (retransformer.isEnabled()) {
                retransformer.retransform(null, sdef.getMatcherSet(), true);
            }

        } else {
            log.info("Spy definition " + sdef.getName() + " has changed.");
        }
    }


    /**
     * Registers a handler that gives definitions for the methods of classes with annotations of a package. Classes
     * loaded already are not retransformed.
     *
     * @return the registration, to be closed when it ends
     */
    AnnotationDefinitions addAnnotationHandler(String annotationPackage, AnnotationHandler handler) {
        AnnotationDefinitions defs = new AnnotationDefinitions(this, annotationPackage, handler);
        synchronized (this) {
            List<AnnotationDefinitions> changed = new ArrayList<AnnotationDefinitions>(annotationDefs);
            changed.add(defs);
            annotationDefs = changed;
        }
        return defs;
    }


    /** For {@link AnnotationDefinitions#close()}. */
    synchronized void removeAnnotationDefinitions(AnnotationDefinitions defs) {
        List<AnnotationDefinitions> changed = new ArrayList<AnnotationDefinitions>(annotationDefs);
        changed.remove(defs);
        annotationDefs = changed;
    }


    /**
     * Removes the contexts of the given definitions.
     *
     * @param removed set that compares by identity
     */
    synchronized void removeContexts(Set<SpyDefinition> removed) {
        if (!removed.isEmpty()) {
            // Iterator removal, as in remove(SpyDefinition)
            ctxById.values().removeIf(ctx -> removed.contains(ctx.getSpyDefinition()));
            ctxInstances.values().removeIf(ctx -> removed.contains(ctx.getSpyDefinition()));
        }
    }


    public SpyDefinition getSdef(String name) {
        return sdefs.get(name);
    }


    public synchronized Set<SpyDefinition> getSdefs() {
        Set<SpyDefinition> ret = new HashSet<SpyDefinition>();
        ret.addAll(sdefs.values());
        return ret;
    }

    /**
     * Sets the Module Manager probed for Module Triggers of each class being loaded.
     */
    public void setModuleManager(ModuleManager moduleManager) {
        this.moduleManager = moduleManager;
    }

    /**
     * Starts recording the classes transformed while a Module starts: one that another thread defines gets the
     * definitions of that moment only, and the retransforms of {@link #add} miss it until its define has ended.
     * Called, as {@link #endModuleStart()}, under the Module Registry lock.
     */
    public void beginModuleStart() {
        if (retransformer.isEnabled()) {
            startSdefs = sdefs;
            recorded = ConcurrentHashMap.newKeySet();
        }
    }

    /** Retransforms the recorded classes that a definition new since {@link #beginModuleStart()} matches. */
    public void endModuleStart() {
        Set<String> names = recorded;
        Map<String, SpyDefinition> before = startSdefs;
        recorded = null;
        startSdefs = null;
        if (names != null && !names.isEmpty() && sdefs != before) {
            retransformer.retransformWhenLoaded(names, clazz -> sdefs.values().stream().anyMatch(sdef ->
                    before.get(sdef.getName()) != sdef && sdef.getMatcherSet().classMatch(clazz, false)));
        }
    }

    @Override
    public byte[] transform(ClassLoader classLoader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] cbf) throws IllegalClassFormatException {
        if (log.isDebugEnabled()) {
            log.debug("Transform: " + className + " (" + classLoader + ")" + " cbr=" + classBeingRedefined);
        }
        if (className == null) {
            nullsEncountered.logCall(1);
            return null;
        }
        try {
            return doTransform(classLoader, className, classBeingRedefined, cbf);
        } catch (Throwable e) {
            log.error("Error transforming class: " + className, e);
            return null;
        }
    }

    private byte[] doTransform(ClassLoader classLoader, String className, Class<?> classBeingRedefined, byte[] cbf) {
        if (Boolean.TRUE.equals(transformLock.get())) {
            return null;
        }

        if (cbf == null || cbf.length < 128 ||
            cbf[0] != (byte)0xca || cbf[1] != (byte)0xfe ||
            cbf[2] != (byte)0xba || cbf[3] != (byte)0xbe) {
            return null;
        }

        String clazzName = className.replace('/', '.');

        ModuleManager mm = moduleManager;
        if (mm != null) {
            mm.probe(clazzName);
        }

        // Before sdefs is read: a transform that comes too late for the recording reads the definitions of a finished start.
        // One that reads recorded just before a start may still see definitions from the middle of that start.
        Set<String> names = recorded;
        if (names != null && classBeingRedefined == null) {
            names.add(clazzName);
        }

        Set<String> currentTransforms = currentTransformsTL.get();
        if (currentTransforms.contains(clazzName)) {
            return null;
        } else {
            currentTransforms.add(clazzName);
        }

        long pt1 = System.nanoTime();
        byte[] buf = cbf;

        List<AnnotationDefinitions> handlers = annotationDefs;
        List<Map<String, List<SpyDefinition>>> annotated = Collections.emptyList();

        try {
            List<SpyDefinition> found = new ArrayList<SpyDefinition>();

            if (log.isTraceEnabled()) {
                log.trace("Encountered class: {}", className);
            }

            long st1 = System.nanoTime();
            for (Map.Entry<String, SpyDefinition> e : sdefs.entrySet()) {
                SpyDefinition sdef = e.getValue();
                if (sdef.getMatcherSet().classMatch(clazzName)) {
                    if (log.isDebugEnabled()) {
                        log.debug("MATCH: Class: " + clazzName + " matcher: " + sdef.getMatcherSet());
                    }
                    found.add(sdef);
                }
            }
            long st2 = System.nanoTime();

            spyLookups.logCall(st2 - st1);

            if (!handlers.isEmpty()) {
                // the handlers only: the definitions are applied to cbf, by method name and descriptor
                byte[] original = classBeingRedefined != null ? originalClassFiles.get(classBeingRedefined) : null;
                annotated = annotationDefinitions(handlers, classLoader, clazzName, original != null ? original : cbf);
            }

            long lt1 = System.nanoTime();
            boolean tracerMatch = tracer.getMatcherSet().classMatch(clazzName);
            long lt2 = System.nanoTime();

            tracerLookups.logCall(lt2 - lt1);

            if (found.size() > 0 || tracerMatch || !annotated.isEmpty()) {

                long tt1 = System.nanoTime();

                if (log.isDebugEnabled()) {
                    log.debug("Transforming class: {} (sdefs found: {}; tracer match: {})", className, found.size(), tracerMatch);
                }

                boolean doComputeFrames = computeFrames && (cbf[7] >= (byte) 0x32);

                ClassReader cr = new ClassReader(cbf);
                ClassLoader cl = effectiveLoader(classLoader);
                int flags = doComputeFrames ? SpyClassWriter.COMPUTE_FRAMES : 0;
                ClassWriter cw = useCustomResolver ? new SpyClassWriter(cr, flags, cl, resolver) : new ClassWriter(cr, flags);
                SpyClassVisitor scv = createVisitor(classLoader, clazzName, found, tracer, cw);
                scv.setClassReader(cr);
                scv.setAnnotationDefinitions(annotated);
                cr.accept(scv, expandedFrames ? ClassReader.EXPAND_FRAMES : 0);

                if(scv.wasBytecodeModified()) {
                    buf = cw.toByteArray();
                }

                long tt2 = System.nanoTime();
                classesTransformed.logCall(tt2 - tt1);
            }
        } finally {
            currentTransforms.remove(clazzName);
            for (int i = 0; i < annotated.size(); i++) {
                handlers.get(i).transformed(annotated.get(i));
            }
        }

        long pt2 = System.nanoTime();
        classesProcessed.logCall(pt2 - pt1);

        if (dumpEnabled) {
            for (Pattern f : dumpFilters) {
                boolean matches = f.matcher(clazzName).matches();
                if (log.isTraceEnabled()) {
                    log.trace("Matching class " + clazzName + " against '" + f + "': " + matches);
                }
                if (matches) {
                    if (log.isDebugEnabled()) {
                        log.debug("Dumping class: " + clazzName);
                    }
                    dump(className, "in", cbf);
                    dump(className, "out", buf);
                    break;
                }
            }
        }

        if (log.isTraceEnabled()) {
            log.trace("Finished transforming class: " + clazzName);
        }

        return buf == cbf ? null : buf;
    }

    /** @return what each handler gives for the class, in the order of the handlers; empty when none gives anything */
    private static List<Map<String, List<SpyDefinition>>> annotationDefinitions(List<AnnotationDefinitions> handlers,
            ClassLoader classLoader, String className, byte[] classBytes) {
        List<Map<String, List<SpyDefinition>>> ret = new ArrayList<Map<String, List<SpyDefinition>>>(handlers.size());
        boolean any = false;
        for (AnnotationDefinitions handler : handlers) {
            handler.removeCollected();
            Map<String, List<SpyDefinition>> defs = handler.definitions(classLoader, className, classBytes);
            any |= !defs.isEmpty();
            ret.add(defs);
        }
        return any ? ret : Collections.<Map<String, List<SpyDefinition>>>emptyList();
    }

    private void dump(String className, String prefix, byte[] buf) {
        OutputStream os = null;
        try {
            File f = new File(new File(dumpDir, prefix), className + ".class");
            if (!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs()) {
                log.error("Cannot create directory: " + f.getParent());
            } else {
                os = new FileOutputStream(f);
                os.write(buf);
            }
        } catch (Exception e) {
            log.error("Error dumping class: " + className, e);
        } finally {
            if (os != null) {
                try {
                    os.close();
                } catch (IOException e) {
                    log.error("Cannot close output stream (dumping " + className + ")", e);
                }
            }
        }
    }


    /**
     * Spawn class visitor for transformed class.
     *
     * @param className class name
     * @param found     spy definitions that match
     * @param cw        output (class writer)
     * @return class visitor for instrumenting this class
     */
    protected SpyClassVisitor createVisitor(ClassLoader classLoader, String className, List<SpyDefinition> found, Tracer tracer, ClassWriter cw) {
        return new SpyClassVisitor(this, classLoader, symbolRegistry, className, found, tracer, cw);
    }

}
