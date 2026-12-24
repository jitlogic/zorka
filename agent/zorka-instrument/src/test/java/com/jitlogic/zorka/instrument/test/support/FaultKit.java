package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.core.ext.ModuleFaults;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.SpyProbe;
import com.jitlogic.zorka.core.spy.SpyReturnProbe;
import com.jitlogic.zorka.core.spy.SpyTimeProbe;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Runs every processor chain of every Module of a catalog with nulls, unexpected types and objects that throw, and
 * reports each processor that throws. In the agent such a throw is contained by {@code DispatchingSubmitter} (the
 * error budget of the Module); here it is a failure, because a processor must treat a value it cannot use as
 * missing.
 *
 * <p>The kit drives the chains directly, as {@link InstrumentFixture#run} does, not through instrumented classes.
 * Per spy definition (once over the catalog, at the first run that registers it) and per value kind of
 * {@link FaultValues}, it runs the stage sequences ENTER, RETURN, SUBMIT and ENTER, ERROR, SUBMIT in a synthetic
 * local trace. Every probe field of a stage gets the value (a time probe a {@code Long}; the error probe a
 * {@link FaultValues.HostileThrowable} for the hostile kinds). A processor that returns null ends its stage only; the
 * next stage starts from a fresh record, so every stage runs for every value.</p>
 */
public final class FaultKit {

    /** What a kit run found and did. */
    public static final class Report {
        private final Set<String> failures = new LinkedHashSet<String>();
        private final Map<String, String> sites = new LinkedHashMap<String, String>();
        private final Set<String> ran = new LinkedHashSet<String>();
        private final Map<String, List<String>> snapshots = new LinkedHashMap<String, List<String>>();

        /**
         * @return one line per distinct failure: {@code <module id> <sdef> <stage> <processor shape> value=<kind>:
         *         <exception>}, {@code <module id> start: ...} for a Module whose fixture did not start, or
         *         {@code <module id> <sdef> TRACE-END ...} for a trace that could not end
         */
        public List<String> failures() {
            return new ArrayList<String>(failures);
        }

        /**
         * @return for each failure the first frames of the exception inside the agent (outside the kit): where to
         *         fix it
         */
        public Map<String, String> sites() {
            return sites;
        }

        /** @return {@code <sdef> <STAGE> <sequence> <kind>} for every chain stage that ran, in run order */
        public Set<String> ran() {
            return ran;
        }

        /** @return {@link ModuleSnapshot} lines by run (Module) id */
        public Map<String, List<String>> snapshots() {
            return snapshots;
        }
    }

    /** Stage sequences by name. */
    static final String SEQ_RETURN = "ENTER>RETURN>SUBMIT";
    static final String SEQ_ERROR = "ENTER>ERROR>SUBMIT";
    private static final int[] RETURN_STAGES = {SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT};
    private static final int[] ERROR_STAGES = {SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT};
    private static final String[] STAGE_NAMES = {"ENTER", "RETURN", "ERROR", "SUBMIT"};

    private FaultKit() {
    }

    /** @return the probes of a stage and each of its processors replaced by what {@code wrap} makes of it */
    public static SpyDefArg[] wrapped(SpyDefinition sdef, int stage, Function<SpyProcessor, SpyProcessor> wrap) {
        List<SpyDefArg> args = new ArrayList<SpyDefArg>(sdef.getProbes(stage));
        for (SpyProcessor p : sdef.getProcessors(stage)) {
            args.add(wrap.apply(p));
        }
        return args.toArray(new SpyDefArg[0]);
    }

    /** @return the sequences of stages, by name */
    public static Map<String, int[]> sequences() {
        Map<String, int[]> ret = new LinkedHashMap<String, int[]>();
        ret.put(SEQ_RETURN, RETURN_STAGES);
        ret.put(SEQ_ERROR, ERROR_STAGES);
        return ret;
    }

    public static String stageName(int stage) {
        return STAGE_NAMES[stage];
    }

    /**
     * @param catalog the catalog the runs belong to
     * @param runs    runs to cover (see {@link CatalogRuns})
     */
    public static Report run(ModuleCatalog catalog, List<CatalogRuns.Run> runs) {
        Report report = new Report();
        Set<String> done = new HashSet<String>();
        for (CatalogRuns.Run run : runs) {
            String id = run.entry().id();
            InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(catalog).tracer(true).dtrace(true)
                .modules(id).prop("zorka.log.exceptions", "no");
            for (Map.Entry<String, String> p : run.props().entrySet()) {
                b.prop(p.getKey(), p.getValue());
            }
            InstrumentFixture f;
            try {
                f = b.start();
            } catch (Throwable e) {
                report.failures.add(id + " start: " + describe(e));
                continue;
            }
            try {
                runFixture(f, run, done, report);
            } finally {
                try {
                    f.close();
                } catch (Throwable e) {
                    report.failures.add(id + " close: " + describe(e));
                }
            }
        }
        return report;
    }

    private static void runFixture(InstrumentFixture f, CatalogRuns.Run run, Set<String> done, Report report) {
        String id = run.entry().id();
        List<String> lines = ModuleSnapshot.lines(f, run.entry());
        report.snapshots.put(id, lines);
        Map<String, Object> values = FaultValues.values(run.entry().className(), lines);
        SymbolRegistry symbols = f.symbols();
        LTraceHandler handler = ((LTracer) f.agent().getTracer()).getLtHandler();
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (!done.add(sdef.getName())) {
                continue;
            }
            ModuleFaults faults = sdef.getFaults();
            String owner = faults != null ? faults.moduleId() : id;
            for (Map.Entry<String, Object> v : values.entrySet()) {
                for (Map.Entry<String, int[]> seq : sequences().entrySet()) {
                    runSequence(f, handler, symbols, owner, sdef, seq.getKey(), seq.getValue(), v.getKey(),
                        v.getValue(), report);
                }
            }
        }
    }

    private static void runSequence(InstrumentFixture f, LTraceHandler handler, SymbolRegistry symbols, String owner,
                                    SpyDefinition sdef, String seq, int[] stages, String kind, Object value,
                                    Report report) {
        SpyContext ctx = new SpyContext(sdef, "fake.Class", "method", "()V", 1);
        Map<String, Object> rec = null;
        int seen = 0;
        handler.traceEnter(symbols.methodId(FaultKit.class.getName(), "run", "()V"), System.nanoTime());
        try {
            for (int stage : stages) {
                if (rec == null) {
                    rec = new HashMap<String, Object>();
                    rec.put(".CTX", ctx);
                    rec.put(".STAGES", seen);
                }
                for (SpyProbe probe : sdef.getProbes(stage)) {
                    rec.put(probe.getDstField(), probeValue(probe, stage, kind, value));
                }
                seen |= 1 << stage;
                rec.put(".STAGES", (Integer) rec.get(".STAGES") | (1 << stage));
                rec.put(".STAGE", stage);
                List<SpyProcessor> chain = sdef.getProcessors(stage);
                for (SpyProcessor p : chain) {
                    try {
                        Map<String, Object> out = p.process(rec);
                        if (out == null) {
                            rec = null;
                            break;
                        }
                        rec = out;
                    } catch (Throwable e) {
                        String line = failure(owner, sdef, stage, p, symbols, kind, e);
                        report.failures.add(line);
                        if (!report.sites.containsKey(line)) {
                            report.sites.put(line, site(e));
                        }
                    }
                }
                if (!chain.isEmpty()) {
                    report.ran.add(sdef.getName() + " " + STAGE_NAMES[stage] + " " + seq + " " + kind);
                }
            }
        } finally {
            try {
                handler.traceReturn(System.nanoTime());
            } catch (Throwable e) {
                String line = owner + " " + sdef.getName() + " TRACE-END " + seq + " value=" + kind + ": "
                    + describe(e);
                report.failures.add(line);
            }
        }
    }

    private static String site(Throwable e) {
        StringBuilder sb = new StringBuilder();
        Throwable t = e;
        int depth = 0;
        while (t != null && depth++ < 4) {
            if (sb.length() > 0) {
                sb.append(" <- caused by ");
            }
            StackTraceElement[] st;
            try {
                st = t.getStackTrace();
            } catch (Throwable x) {
                st = new StackTraceElement[0];   // an injected value that cannot say where it came from
            }
            int n = 0;
            for (StackTraceElement el : st) {
                if (!el.getClassName().startsWith("com.jitlogic.zorka.")
                    || el.getClassName().startsWith(FaultKit.class.getPackage().getName())) {
                    continue;
                }
                sb.append(n == 0 ? "" : " < ").append(el.getClassName().replaceAll("^.*\\.", ""))
                    .append('.').append(el.getMethodName()).append(':').append(el.getLineNumber());
                if (++n == 3) {
                    break;
                }
            }
            Throwable cause = safeCause(t);
            t = cause == t ? null : cause;
        }
        return sb.toString();
    }

    private static Object probeValue(SpyProbe probe, int stage, String kind, Object value) {
        if (probe instanceof SpyTimeProbe) {
            return Long.valueOf(System.nanoTime());
        }
        if (probe instanceof SpyReturnProbe && stage == SpyLib.ON_ERROR && FaultValues.isHostile(kind)) {
            return new FaultValues.HostileThrowable();
        }
        return value;
    }

    private static String failure(String owner, SpyDefinition sdef, int stage, SpyProcessor p, SymbolRegistry symbols,
                                  String kind, Throwable e) {
        String shape;
        try {
            shape = ProcessorShape.render(p, symbols);
        } catch (Throwable t) {
            shape = "<unrenderable " + p.getClass().getName() + ">";
        }
        return owner + " " + sdef.getName() + " " + STAGE_NAMES[stage] + " " + shape + " value=" + kind + ": "
            + describe(e);
    }

    /** @return {@code toString()} of the exception and {@code caused by <toString()>} for each cause */
    static String describe(Throwable e) {
        StringBuilder sb = new StringBuilder(safeToString(e));
        Set<Throwable> seen = Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable, Boolean>());
        seen.add(e);
        Throwable c = safeCause(e);
        while (c != null && seen.add(c)) {
            sb.append(" caused by ").append(safeToString(c));
            c = safeCause(c);
        }
        return sb.toString();
    }

    /** @return the cause, or null when there is none or the accessor throws (the end of the chain) */
    private static Throwable safeCause(Throwable t) {
        try {
            return t.getCause();
        } catch (Throwable x) {
            return null;
        }
    }

    private static String safeToString(Throwable t) {
        try {
            return t.toString();
        } catch (Throwable x) {
            return "<unprintable " + t.getClass().getName() + ">";
        }
    }
}
