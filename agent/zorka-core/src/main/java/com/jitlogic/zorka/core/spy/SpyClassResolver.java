/*
 * Copyright (c) 2012-2020 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.core.spy;

import com.jitlogic.zorka.common.stats.MethodCallStatistic;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

public class SpyClassResolver {

    private static final Logger log = LoggerFactory.getLogger(SpyClassResolver.class);

    private static volatile SpyClassResolver instance;

    private Map<String,CachedClassInfo> cache = new HashMap<String, CachedClassInfo>();

    public final static String OBJECT_CLAZZ = "java.lang.Object";

    private MethodCallStatistic numCalls, classGets;
    private MethodCallStatistic cacheHits, cacheMisses;
    private MethodCallStatistic residentGets, bytecodeGets, bytecodeMisses;

    /**
     * Returns resolver of the agent (the one of the latest class transformer created), for code that has no
     * reference to the transformer, as retransform selection. Creates one if there is none.
     */
    public static SpyClassResolver instance() {
        SpyClassResolver r = instance;
        if (r == null) {
            synchronized (SpyClassResolver.class) {
                if (instance == null) {
                    instance = new SpyClassResolver(new MethodCallStatistics());
                }
                r = instance;
            }
        }
        return r;
    }

    /**
     * Sets resolver returned by {@link #instance()}.
     */
    static void setInstance(SpyClassResolver resolver) {
        instance = resolver;
    }

    public SpyClassResolver(MethodCallStatistics stats) {
        numCalls = stats.getMethodCallStatistic("CrvCalls");
        classGets = stats.getMethodCallStatistic("CrvClassGets");
        cacheHits = stats.getMethodCallStatistic("CrvCacheHits");
        cacheMisses = stats.getMethodCallStatistic("CrvCacheMisses");
        residentGets = stats.getMethodCallStatistic("CrvResidentGets");
        bytecodeGets = stats.getMethodCallStatistic("CrvBytecodeGets");
        bytecodeMisses = stats.getMethodCallStatistic("CrvBytecodeMisses");
    }

    public String getCommonSuperClass(ClassLoader loader, String type1, String type2) {

        numCalls.logCall();

        if (log.isDebugEnabled()) {
            log.debug("Looking for common superclass of " + type1 + " and " + type2);
        }

        if (OBJECT_CLAZZ.equals(type1) || OBJECT_CLAZZ.equals(type2)) {
            return OBJECT_CLAZZ;
        }

        CachedClassInfo ci1 = getClassInfo(loader, type1), ci2 = getClassInfo(loader, type2);

        CachedClassInfo rslt = null;

        if (ci1 == null || ci2 == null) {
            log.warn("Either class was not loaded nor visible in classloader path. Returning 'java.lang.Object' as common supertype: " +
                    type1 + ", " + type2);
            return OBJECT_CLAZZ;
        }

        if (!ci1.isInterface() && !ci2.isInterface()) {
            // Both are classes

            List<CachedClassInfo> cs1 = getAllSuperclasses(loader, ci1), cs2 = getAllSuperclasses(loader, ci2);
            cs1.add(ci1); cs2.add(ci2);

            int csl = Math.min(cs1.size(), cs2.size());

            for (int i = 0; i < csl; i++) {
                if (cs1.get(i).getClassName().equals(cs2.get(i).getClassName())) {
                    rslt = cs1.get(i);
                }
            }
        } else if (ci1.isInterface() && ci2.isInterface()) {
            return OBJECT_CLAZZ;
        } else {
            CachedClassInfo ci = ci1.isInterface() ? ci1 : ci2, co = ci1.isInterface() ? ci2 : ci1;

            while (!OBJECT_CLAZZ.equals(co.getClassName())) {
                if (interfaceMatches(loader, ci, co)) {
                    return ci.getClassName();
                }
                co = getClassInfo(loader, co.getSuperclassName());
            }

            return OBJECT_CLAZZ;
        }

        return rslt != null ? rslt.getClassName() : OBJECT_CLAZZ;
    }

    private boolean interfaceMatches(ClassLoader loader, CachedClassInfo ci, CachedClassInfo cc) {
        String[] ifcs = cc.getInterfaceNames();
        if (ifcs != null) {
            // Check for direct interface implementation
            for (String ifc : ifcs) {
                if (ci.getClassName().equals(ifc)) {
                    return true;
                }
            }
            // Check for indirect interface implementation
            for (String ifc : ifcs) {
                CachedClassInfo ci1 = getClassInfo(loader, ifc);
                if (ci1 != null && interfaceMatches(loader, ci, ci1)) {
                    return true;
                }
            }
        }

        return false;
    }

    public List<CachedClassInfo> getAllSuperclasses(ClassLoader loader, String type) {
        CachedClassInfo ci = getClassInfo(loader, type);
        return ci != null ? getAllSuperclasses(loader, ci) : null;
    }


    private List<CachedClassInfo> getAllSuperclasses(ClassLoader loader, CachedClassInfo ci) {
        List<CachedClassInfo> rslt = new ArrayList<CachedClassInfo>();

        CachedClassInfo i = ci;

        while (i.getSuperclassName() != null && !"java.lang.Object".equals(i.getClassName())) {
            i = getClassInfo(loader, i.getSuperclassName());
            rslt.add(i);
        }

        Collections.reverse(rslt);

        return rslt;
    }


    public CachedClassInfo getClassInfo(ClassLoader loader, String type) {

        if (log.isTraceEnabled()) {
            log.trace("Class: " + type + ", cached: " + cache.size() + ", loader=" + loader);
        }

        classGets.logCall(1);

        CachedClassInfo rslt = getCached(type);

        if (rslt != null) {
            cacheHits.logCall();
            return rslt;
        }

        cacheMisses.logCall();

        Class<?> clazz = SpyClassLookup.INSTANCE.findLoadedClass(loader, type);
        if (clazz != null) {
            Class<?>[] ifcs = clazz.getInterfaces();
            String[] interfaces = new String[ifcs != null ? ifcs.length : 0];
            if (ifcs != null) {
                for (int i = 0; i < interfaces.length; i++) {
                    interfaces[i] = ifcs[i].getName();
                }
            }
            rslt = new CachedClassInfo(
                    clazz.isInterface() ? CachedClassInfo.IS_INTERFACE : 0,
                    clazz.getName(),
                    clazz.getSuperclass() != null ? clazz.getSuperclass().getName() : null,
                    interfaces);
            setCached(type, rslt);
            residentGets.logCall();
            return rslt;
        }

        return readAndCache(loader, type);
    }


    /**
     * Reads class info from class bytes and caches it (counting the read).
     *
     * @return class info or null if bytes are missing or cannot be parsed
     */
    private CachedClassInfo readAndCache(ClassLoader loader, String type) {
        CachedClassInfo ci = readClassInfo(loader, type);

        if (ci != null) {
            setCached(type, ci);
            bytecodeGets.logCall();
        }

        return ci;
    }


    /**
     * Returns class info with annotations, read from class bytes (cached). Never looks for loaded classes and
     * never loads any.
     *
     * @return class info, or null if class bytes are not available
     */
    public CachedClassInfo getBytecodeInfo(ClassLoader loader, String type) {
        CachedClassInfo ci = getCached(type);

        if (ci != null && ci.getClassAnnotations() != null) {
            cacheHits.logCall();
            return ci;
        }

        return readAndCache(loader, type);
    }


    /**
     * Collects all superclasses (nearest first, {@code java.lang.Object} excluded) and all interfaces of a class
     * (declared by the class, any superclass or any super-interface) from class bytes. A supertype whose bytes are
     * not available is listed but nothing above it is known.
     *
     * @param loader         loader to read class bytes through
     * @param superName      name of the class's superclass
     * @param interfaces     names of interfaces declared by the class
     * @param allSuperclasses output: superclass names
     * @param allInterfaces  output: interface names
     */
    public void collectSupertypes(ClassLoader loader, String superName, List<String> interfaces,
                                  List<String> allSuperclasses, List<String> allInterfaces) {

        Set<String> seen = new HashSet<String>();
        List<String> ifcQueue = new ArrayList<String>(interfaces);

        String cur = superName;

        while (cur != null && !OBJECT_CLAZZ.equals(cur) && seen.add(cur)) {
            allSuperclasses.add(cur);
            CachedClassInfo ci = getHierarchyInfo(loader, cur);
            if (ci == null) {
                break;
            }
            ifcQueue.addAll(Arrays.asList(ci.getInterfaceNames()));
            cur = ci.getSuperclassName();
        }

        Set<String> seenIfcs = new HashSet<String>();

        for (int i = 0; i < ifcQueue.size(); i++) {
            String ifc = ifcQueue.get(i);
            if (!seenIfcs.add(ifc)) {
                continue;
            }
            allInterfaces.add(ifc);
            CachedClassInfo ci = getHierarchyInfo(loader, ifc);
            if (ci != null) {
                ifcQueue.addAll(Arrays.asList(ci.getInterfaceNames()));
            }
        }
    }


    private CachedClassInfo getHierarchyInfo(ClassLoader loader, String type) {
        classGets.logCall(1);

        CachedClassInfo ci = getCached(type);

        if (ci != null) {
            cacheHits.logCall();
            return ci;
        }

        cacheMisses.logCall();

        return readAndCache(loader, type);
    }


    /**
     * Reads class header and annotations from class bytes found through loader's resources.
     *
     * @return class info or null if bytes are missing or cannot be parsed
     */
    private CachedClassInfo readClassInfo(ClassLoader loader, String type) {
        byte[] classBytes = readClassBytes(loader, type);

        if (classBytes == null) {
            bytecodeMisses.logCall();
            if (log.isDebugEnabled()) {
                log.debug("Bytecode for class not found: " + type + " (using class loader: " + loader + ")");
            }
            return null;
        }

        try {
            ClassReader reader = new ClassReader(classBytes);
            String[] ifcs = reader.getInterfaces();

            for (int i = 0; i < ifcs.length; i++) {
                ifcs[i] = ifcs[i].replace('/', '.').intern();
            }

            final Set<String> classAnns = new LinkedHashSet<String>(), methodAnns = new LinkedHashSet<String>();

            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    classAnns.add(desc.replace('/', '.').intern());
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] exs) {
                    if ("<init>".equals(name) || "<clinit>".equals(name)) {
                        return null;
                    }
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                            methodAnns.add(desc.replace('/', '.').intern());
                            return null;
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

            return new CachedClassInfo(
                    0 != (Opcodes.ACC_INTERFACE & reader.getAccess()) ? CachedClassInfo.IS_INTERFACE : 0,
                    reader.getClassName().replace('/', '.').intern(),
                    reader.getSuperName() != null ? reader.getSuperName().replace('/', '.').intern() : null,
                    ifcs,
                    classAnns.toArray(new String[0]), methodAnns.toArray(new String[0]));
        } catch (RuntimeException e) {
            bytecodeMisses.logCall();
            log.debug("Cannot parse bytecode of class " + type + ": " + e);
            return null;
        }
    }


    private byte[] readClassBytes(ClassLoader loader, String type) {
        InputStream is = loader.getResourceAsStream(type.replace('.', '/') + ".class");

        if (is == null) {
            return null;
        }

        try {
            return ZorkaUtil.slurp(is);
        } catch (Exception e) {
            log.error("Error reading class bytecode: ", e);
            return null;
        } finally {
            try {
                is.close();
            } catch (IOException e) {
                log.error("Cannot close stream: ", e);
            }
        }
    }

    private synchronized CachedClassInfo getCached(String type) {
        return cache.get(type);
    }

    private synchronized void setCached(String type, CachedClassInfo ci) {
        cache.put(type, ci);
    }

    private synchronized void delCached(String type) {
        cache.remove(type);
    }

    public synchronized int getCacheSize() {
        return cache.size();
    }
}
