package com.jitlogic.zorka.instrument.test.parity;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Loads the BSH script of a Module id and the Module into two fresh agents, one after the other, and compares what
 * they register. Every difference has to be explained in {@code parity/<id>.txt} (see {@link Explanations}).
 */
public final class ParityHarness {

    private final ModuleCatalog catalog;
    private final Function<String, String> explanationSource;

    /**
     * @param catalog           catalog of the Module side
     * @param explanationSource Module id to the text of its explanation file, null when there is none
     */
    public ParityHarness(ModuleCatalog catalog, Function<String, String> explanationSource) {
        this.catalog = catalog;
        this.explanationSource = explanationSource;
    }

    /** @return a source reading {@code <root><id>.txt} from the class path (UTF-8), for example root {@code parity/} */
    public static Function<String, String> classpathSource(final String root) {
        return new Function<String, String>() {
            @Override
            public String apply(String id) {
                try (InputStream in = ParityHarness.class.getResourceAsStream("/" + root + id + ".txt")) {
                    if (in == null) {
                        return null;
                    }
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
                        out.write(buf, 0, n);
                    }
                    return new String(out.toByteArray(), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new IllegalStateException("Cannot read " + root + id + ".txt", e);
                }
            }
        };
    }

    public List<ParityResult> runAll(Collection<String> ids) {
        List<ParityResult> ret = new ArrayList<ParityResult>();
        for (String id : ids) {
            ret.add(run(id));
        }
        return ret;
    }

    /** @return the failing results, as one message; empty when all are ok */
    public static String report(List<ParityResult> results) {
        StringBuilder sb = new StringBuilder();
        for (ParityResult r : results) {
            sb.append(r.message());
        }
        return sb.toString();
    }

    /** Runs both sides of one Module id. Never throws for a problem of the id: it is a failure of the result. */
    public ParityResult run(String id) {
        ParityResult result = new ParityResult(id);

        Explanations own;
        try {
            own = explanations(id);
        } catch (IllegalArgumentException e) {
            return result.failure(e.getMessage());
        }

        String scriptPath = "/com/jitlogic/zorka/scripts/" + id + ".bsh";
        if (ParityHarness.class.getResource(scriptPath) == null) {
            return result.failure("no BSH script " + scriptPath + " on the class path");
        }

        List<String> bsh;
        try (InstrumentFixture f = fixture(own, false, null)) {
            defineScriptGlobals(f);
            String rslt = f.agent().getZorkaAgent().require(id + ".bsh");
            if (rslt != null && rslt.startsWith("Error")) {
                return result.failure("BSH side: " + rslt);
            }
            if (f.configErrors() > 0) {
                return result.failure("BSH side: " + f.configErrors() + " config error(s), see the log");
            }
            bsh = ParitySnapshot.bshLines(f, id);
        } catch (RuntimeException | Error e) {
            return result.failure("BSH side: " + e);
        }

        ModuleCatalog.Entry entry = entry(id);
        if (entry == null) {
            return result.failure(id + " is not a catalog id");
        }

        List<String> mod;
        try (InstrumentFixture f = fixture(own, true, id)) {
            if (!f.createdModules().contains(id)) {
                return result.failure("Module side: " + id + " was not created (created: " + f.createdModules() + ")");
            }
            if (f.configErrors() > 0) {
                return result.failure("Module side: " + f.configErrors() + " config error(s), see the log");
            }
            mod = ParitySnapshot.moduleLines(f, entry);
        } catch (RuntimeException | Error e) {
            return result.failure("Module side: " + e);
        }

        Set<String> explained = new LinkedHashSet<String>(own.lines());
        for (String line : mod) {
            if (line.startsWith("requires ")) {
                try {
                    explained.addAll(explanations(line.substring("requires ".length())).lines());
                } catch (IllegalArgumentException e) {
                    result.failure(e.getMessage());
                }
            }
        }

        List<String> diff = ParitySnapshot.diff(bsh, mod);
        List<String> unexplained = new ArrayList<String>();
        for (String line : diff) {
            if (!explained.contains(line)) {
                unexplained.add(line);
            }
        }
        List<String> stale = new ArrayList<String>();
        for (String line : own.lines()) {
            if (!diff.contains(line)) {
                stale.add(line);
            }
        }
        result.diff(diff, unexplained, stale);
        return result;
    }

    /**
     * Defines the globals that scripts take for granted in production. init.bsh requires jvm.bsh, which sets
     * {@code _agent_attrs} (jvm.bsh:167) and which scripts building definitions use. Only the global is defined:
     * loading jvm.bsh would put its own definitions and excludes into the BSH snapshot.
     */
    static void defineScriptGlobals(InstrumentFixture f) {
        f.agent().getZorkaAgent().put("_agent_attrs", f.agent().getConfig().mapCfg("agent.attrs"));
    }

    private Explanations explanations(String id) {
        String text = explanationSource.apply(id);
        return text != null ? Explanations.parse(id, text) : Explanations.empty();
    }

    private ModuleCatalog.Entry entry(String id) {
        for (ModuleCatalog.Entry e : catalog.entries()) {
            if (e.id().equals(id)) {
                return e;
            }
        }
        return null;
    }

    private InstrumentFixture fixture(Explanations own, boolean moduleSide, String moduleId) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(catalog).tracer(true).dtrace(true);
        for (Map.Entry<String, String> p : own.sharedProps().entrySet()) {
            b.prop(p.getKey(), p.getValue());
        }
        if (moduleSide) {
            b.modules(moduleId);
        } else {
            for (Map.Entry<String, String> p : own.bshOnlyProps().entrySet()) {
                b.prop(p.getKey(), p.getValue());
            }
        }
        return b.start();
    }
}
