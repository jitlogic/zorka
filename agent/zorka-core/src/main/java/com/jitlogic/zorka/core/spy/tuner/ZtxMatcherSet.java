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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.spy.tuner;

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicMethod;
import com.jitlogic.zorka.common.util.AgentResources;
import com.jitlogic.zorka.core.spy.PatternMatcherSet;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.core.spy.SpyMatcherSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ZtxMatcherSet implements SpyMatcherSet {

    private final static Logger log = LoggerFactory.getLogger(ZtxMatcherSet.class);

    /**
     * Excluded methods (class, method, signature). Kept apart from the symbol registry:
     * most of them are never instrumented, so their names would only take memory there.
     */
    private final NameHashSet methods = new NameHashSet();

    /** Ids of the methods that stay traced for a Probe, see {@link #setProbeTraced}. */
    private final Set<Integer> probeTraced = ConcurrentHashMap.newKeySet();

    private SymbolRegistry registry;

    private volatile PatternMatcherSet patternMatcherSet;

    private final AbstractZtxReader reader = new AbstractZtxReader() {
        @Override
        public void add(String p, String c, String m, String s) {
            methods.add(p.length() > 0 ? p + "." + c : c, m, s);
        }
    };

    private Map<String,String> ztxs = new ConcurrentHashMap<String, String>();

    private File ztxDir;
    private File ztxLog;

    /**
     * Default tracer exclusions, the one list used by the agent (TracerModule). Numbered classes (JDK proxies,
     * generated reflection accessors) are masks here, not .ztx entries: their numbers differ from run to run.
     * CarrierThread is here because the whole class must stay out (.ztx entries exclude only the methods they name):
     * a carrier thread runs it while its virtual thread is not yet unmounted, and tracer code there may deadlock.
     */
    public final static List<String> INITIAL_EXCLUSIONS = Collections.unmodifiableList(Arrays.asList(
            "100:com.jitlogic.zorka.**",
            "java.**",
            "sun.reflect.**",
            "sun.awt.**",
            "com.sun.beans.**",
            "sun.security.**",
            "$Proxy*",
            "**.$Proxy*",
            "**$$Lambda$**",
            "jdk.internal.reflect.Generated*Accessor*",
            "jdk.internal.misc.CarrierThread"
    ));

    /**
     * @param ztxDir directory with {@code .ztx} files, or null: none is scanned
     * @param ztxLog file of the added exclusions, or null: they are kept in memory only
     */
    public ZtxMatcherSet(File ztxDir, File ztxLog, SymbolRegistry registry, boolean initExcl, boolean scanZtx) {
        this.registry = registry;
        this.ztxDir = ztxDir;
        this.ztxLog = ztxLog;

        patternMatcherSet = new PatternMatcherSet();

        if (initExcl) {
            for (String xcl : INITIAL_EXCLUSIONS) {
                patternMatcherSet = patternMatcherSet.include(SpyMatcher.fromString(xcl).exclude());
            }
            patternMatcherSet = patternMatcherSet.include(SpyMatcher.fromString("**").forTrace().priority(1000));
        }

        if (scanZtx) {
            // Later scan wins in ztxs: tuner/ goes last, so its file overrides the embedded one of the same name.
            scanZtxClasspath();
            scanZtxDir();
        }

        log.info("Tracer exclusion packages found: " + ztxs.keySet());

        // A log inside the directory has been loaded by the scan of the directory.
        if (ztxLog != null && ztxLog.isFile() && (ztxDir == null || !ztxDir.getPath().equals(ztxLog.getParent()))) {
            loadZtx(ztxLog);
        }
    }

    @Override
    public boolean classMatch(String className) {
        if (!patternMatcherSet.classMatch(className)) return false;

        // loads the .ztx files of the package; their entries exclude methods, not the class
        probe(className);
        return true;
    }

    @Override
    public boolean classMatch(Class<?> clazz, boolean matchMethods) {
        String className = clazz.getName();
        return classMatch(className);
    }

    @Override
    public boolean methodMatch(String cn, List<String> sc, List<String> asc, List<String> ca, List<String> ci,
                               List<String> aci, int acc, String mn, String ms, List<String> ma) {

        if (!patternMatcherSet.methodMatch(cn, sc, asc, ca, ci, aci, acc, mn, ms, ma)) return false;

        synchronized (this) {
            return !methods.contains(cn, mn, ms);
        }
    }

    @Override
    public synchronized void clear() {
        methods.clear();
        patternMatcherSet.clear();
    }


    public synchronized void include(SpyMatcher... includes) {
        patternMatcherSet = patternMatcherSet.include(includes);
    }


    private synchronized void scanZtxDir() {
        String[] lst = ztxDir != null ? ztxDir.list() : null;
        if (lst != null) {
            for (String fname : lst) {
                File f = new File(ztxDir, fname);
                if (f.isFile() && fname.endsWith(".ztx")) {
                    if (fname.startsWith("_")) {
                        loadZtx("file:"+f.getPath());
                    } else {
                        ztxs.put(fname.substring(0, fname.length()-4), "file:"+f.getPath());
                    }
                }
            }
        }
    }


    /**
     * Reads an embedded pkgs.lst: one ztx file name per line. Each line is trimmed once, so the
     * prefix key and the classpath path come from the same value. Blank lines are skipped.
     */
    public static Map<String,String> readPkgsList(Reader r) throws IOException {
        Map<String,String> pkgs = new LinkedHashMap<String,String>();
        BufferedReader rdr = new BufferedReader(r);
        for (String line = rdr.readLine(); line != null; line = rdr.readLine()) {
            String f = line.trim();
            if (f.length() > 0) {
                pkgs.put(f.substring(0, f.length()-4), "classpath:/com/jitlogic/zorka/ztx/" + f);
            }
        }
        return pkgs;
    }

    private synchronized void scanZtxClasspath() {
        InputStream is = AgentResources.open("/com/jitlogic/zorka/ztx/pkgs.lst");

        if (is != null) {
            try {
                ztxs.putAll(readPkgsList(new InputStreamReader(is)));
            } catch (IOException e) {
                log.error("I/O error while reading embedded trace exclusions list.");
            } finally {
                try {
                    is.close();
                } catch (IOException e) {
                    log.error("I/O error while closing embedded trace exclusions list.");
                }
            }
        } else {
            log.warn("Embedded trace exclusions list not found.");
        }

    }

    private synchronized void loadZtx(File f) {
        loadZtx("file:"+f.getPath());
    }

    private synchronized void loadZtx(String path) {
        log.info("Loading: " + path);
        InputStream is = null;
        try {
            if (path.startsWith("file:")) {
                is = new FileInputStream(path.substring(5));
                reader.read(is);
            } else if (path.startsWith("classpath:")) {
                is = AgentResources.open(path.substring(10));
                if (is != null) {
                    reader.read(is);
                } else {
                    log.error("Tracer exclusion file " + path.substring(10) + " not found in classpath.");
                }
            } else {
                log.error("Invalid exclusion file path prefix: " + path);
            }
        } catch (Exception e) {
            log.error("Error occured when loading tracer exclusion file: " + path, e);
        } finally {
            if (is != null) {
                try {
                    is.close();
                } catch (IOException e) {
                    log.error("Error when closing tracer exclusion file: " + path, e);
                }
            }
        }
    }


    private synchronized void probe(String className) {

        Set<String> found = null;

        for (Map.Entry<String,String> e : ztxs.entrySet()) {
            if (className.startsWith(e.getKey())) {
                loadZtx(e.getValue());
                if (found == null) found = new HashSet<String>();
                found.add(e.getKey());
            }
        }

        if (found != null) {
            for (String s : found) {
                ztxs.remove(s);
            }
        }
    }


    public synchronized void add(String className, String methodName, String methodSignature) {
        if (!methods.contains(className, methodName, methodSignature)) {
            methods.add(className, methodName, methodSignature);

            if (ztxLog == null) {
                return;
            }

            OutputStream os = null;

            try {
                int idx = className.lastIndexOf('.');
                String pkg = idx > 0 ? className.substring(0, idx) : "";
                String cls = idx > 0 ? className.substring(idx+1, className.length()) : className;
                String s = pkg+"|"+cls+"|"+methodName+"|"+methodSignature+"\n";
                File dir = ztxLog.getAbsoluteFile().getParentFile();
                if (dir != null && !dir.isDirectory()) {
                    dir.mkdirs();  // failure falls through to the FileOutputStream error below
                }
                os = new FileOutputStream(ztxLog, true);
                os.write(s.getBytes());
            } catch (Exception e) {
                log.error("Cannot write to file: " + ztxLog, e);
            } finally {
                try {
                    if (os != null) os.close();
                } catch (IOException e) {
                    log.error("Cannot close file: " + ztxLog, e);
                }
            }
        }
    }

    /** @return true when the method with this id in the symbol registry is excluded */
    public synchronized boolean isExcluded(int mid) {
        SymbolicMethod sm = registry.methodDef(mid);
        return sm != null && methods.contains(registry.symbolName(sm.getClassId()),
                registry.symbolName(sm.getMethodId()), registry.symbolName(sm.getSignatureId()));
    }

    /**
     * Records whether the method with this id in the symbol registry stays traced because a Probe matches it, so that
     * excluding it would not change its bytecode. Set by every transform that traces the method; the last one wins.
     * {@link #clear} keeps it, as it describes the instrumented code and not the matchers.
     */
    public void setProbeTraced(int mid, boolean traced) {
        if (traced) {
            probeTraced.add(mid);
        } else {
            probeTraced.remove(mid);
        }
    }

    /** @return true when the method with this id stays traced for a Probe, see {@link #setProbeTraced} */
    public boolean isProbeTraced(int mid) {
        return probeTraced.contains(mid);
    }

    public List<SpyMatcher> getMatchers() {
        return patternMatcherSet.getMatchers();
    }

    public PatternMatcherSet getPatternMatcherSet() {
        return patternMatcherSet;
    }

    public synchronized void setPatternMatcherSet(PatternMatcherSet newSet) {
        this.patternMatcherSet = newSet;
    }
}
