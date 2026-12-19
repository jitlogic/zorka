package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.core.spy.SpyDefinition;

import javax.management.JMException;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Load check of the Modules of a catalog: each entry alone (in a fresh {@link InstrumentFixture}), and, with two
 * or more entries, all of them together. It uses no JUnit class: the class loading safety tests run it inside the
 * recording class loader.
 *
 * <p>Which spy definitions a Module registers is not checked here (ModuleGoldenUnitTest does
 * that); only that each registered one can instrument something.</p>
 */
public final class ModuleLoadCheck {

    private static final int STAGES = 4;

    private ModuleLoadCheck() {
    }

    /**
     * @param catalogRef {@code "<class>#<static method>"} of a no-argument method returning a
     *                   {@link ModuleCatalog}, resolved by the class loader of this class
     * @param tracer     {@code tracer} and {@code tracer.distributed} on or off
     * @param propsById  configuration properties by Module id: a run of one Module gets its entry, the run of all
     *                   Modules together the union (catalog order, a later one wins); after the agent started each
     *                   given key must have the given value, else the run reports {@code prop <key> not applied}
     * @return problems found, one per failing run, each starting with the Module id (or {@code *} for the whole
     *         run); empty when all is well
     */
    public static List<String> run(String catalogRef, boolean tracer,
                                    Map<String, Map<String, String>> propsById) {
        ModuleCatalog catalog = resolve(catalogRef);
        List<String> ids = new ArrayList<String>();
        for (ModuleCatalog.Entry e : catalog.entries()) {
            ids.add(e.id());
        }
        List<String> problems = new ArrayList<String>();
        String mode = tracer ? "tracer on" : "tracer off";
        for (String id : ids) {
            List<String> reasons = check(catalog, Collections.singletonList(id), tracer, propsFor(propsById, id));
            if (!reasons.isEmpty()) {
                problems.add(id + " (" + mode + "): " + join(reasons));
            }
        }
        if (ids.size() >= 2) {
            Map<String, String> union = new LinkedHashMap<String, String>();
            for (String id : ids) {
                union.putAll(propsFor(propsById, id));
            }
            problems.addAll(checkTogether(catalog, ids, tracer, union));
        }
        return problems;
    }

    private static Map<String, String> propsFor(Map<String, Map<String, String>> propsById, String id) {
        Map<String, String> p = propsById.get(id);
        return p != null ? p : Collections.<String, String>emptyMap();
    }

    private static List<String> checkTogether(ModuleCatalog catalog, List<String> ids, boolean tracer,
                                              Map<String, String> props) {
        List<String> problems = new ArrayList<String>();
        List<String> created = new ArrayList<String>();
        List<String> reasons = check(catalog, ids, tracer, props, created);
        for (String id : ids) {
            if (!created.contains(id)) {
                problems.add(id + " (all): not created");
            }
        }
        reasons.remove("not created");
        if (!reasons.isEmpty()) {
            problems.add("* (all): " + join(reasons));
        }
        return problems;
    }

    private static List<String> check(ModuleCatalog catalog, List<String> ids, boolean tracer,
                                      Map<String, String> props) {
        return check(catalog, ids, tracer, props, new ArrayList<String>());
    }

    /** @return {@code prop <key> not applied} for each wanted property whose value the agent's properties do not hold */
    public static List<String> unappliedProps(Map<String, String> wanted, java.util.Properties actual) {
        List<String> ret = new ArrayList<String>();
        for (Map.Entry<String, String> p : wanted.entrySet()) {
            if (!p.getValue().equals(actual.getProperty(p.getKey()))) {
                ret.add("prop " + p.getKey() + " not applied");
            }
        }
        return ret;
    }

    /** Runs one fixture; fills {@code createdOut}; returns the reasons ("not created" at most once). */
    private static List<String> check(ModuleCatalog catalog, List<String> ids, boolean tracer,
                                      Map<String, String> props, List<String> createdOut) {
        List<String> reasons = new ArrayList<String>();
        InstrumentFixture f = null;
        try {
            InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(catalog).tracer(tracer).dtrace(tracer)
                .modules(ids.toArray(new String[0]));
            for (Map.Entry<String, String> p : props.entrySet()) {
                b.prop(p.getKey(), p.getValue());
            }
            f = b.start();
            reasons.addAll(unappliedProps(props, f.agent().getConfig().getProperties()));
            createdOut.addAll(f.createdModules());
            for (String id : ids) {
                if (!createdOut.contains(id)) {
                    reasons.add("not created");
                    break;
                }
            }
            long errors = f.configErrors();
            if (errors > 0) {
                reasons.add(errors + " config errors");
            }
            for (Map.Entry<String, SpyDefinition> e : f.sdefs().entrySet()) {
                reasons.addAll(sdefProblems(e.getKey(), e.getValue()));
            }
        } catch (Throwable e) {
            reasons.add("start failed: " + e);
        } finally {
            if (f != null) {
                try {
                    f.close();
                } catch (Throwable e) {
                    reasons.add("close failed: " + e);
                }
            }
            // also when start() failed (f == null): it may have registered a stats MBean before it failed
            removeStatsMBeans();
        }
        return reasons;
    }

    /**
     * Stats MBeans (for example {@code SqlStats} of {@code sql}) live in the platform MBean server, which outlives
     * the agent. One a run left in a recording class loader would make the next run, in the test's own class loader,
     * fail with a {@code ClassCastException} when it reads it back: remove them after each run, whether it started
     * or not. The removal is deliberately not limited to the MBeans the run registered: one left by an earlier test
     * class (also in its own class loader) is just as stale.
     */
    private static void removeStatsMBeans() {
        try {
            MBeanServer mbs = ManagementFactory.getPlatformMBeanServer();
            for (ObjectName name : mbs.queryNames(new ObjectName("zorka:type=ZorkaStats,*"), null)) {
                mbs.unregisterMBean(name);
            }
        } catch (JMException e) {
            // best effort: a stale MBean only makes a later run report it
        }
    }

    private static List<String> sdefProblems(String name, SpyDefinition sdef) {
        List<String> ret = new ArrayList<String>();
        if (sdef.getMatcherSet().getMatchers().isEmpty()) {
            ret.add("spy definition " + name + " has no matcher");
        }
        boolean any = false;
        for (int stage = 0; stage < STAGES; stage++) {
            if (!sdef.getProbes(stage).isEmpty() || !sdef.getProcessors(stage).isEmpty()) {
                any = true;
            }
        }
        if (!any) {
            ret.add("spy definition " + name + " has no probe and no processor");
        }
        return ret;
    }

    private static String join(List<String> reasons) {
        StringBuilder sb = new StringBuilder();
        for (String r : reasons) {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(r);
        }
        return sb.toString();
    }

    private static ModuleCatalog resolve(String ref) {
        int ix = ref.indexOf('#');
        if (ix <= 0 || ix == ref.length() - 1) {
            throw new IllegalArgumentException("Catalog reference must be <class>#<static method>: " + ref);
        }
        try {
            Class<?> c = Class.forName(ref.substring(0, ix), true, ModuleLoadCheck.class.getClassLoader());
            Method m = c.getMethod(ref.substring(ix + 1));
            return (ModuleCatalog) m.invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("Cannot resolve catalog " + ref + ": " + e, e);
        }
    }
}
