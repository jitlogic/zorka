package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Compares what each Module of {@code BuiltinModules.catalog()} registers (spy definitions, tracer matchers, required
 * Modules, triggers; see {@link ModuleSnapshot}) with its golden file {@code src/test/resources/modules/<id>.txt},
 * created with tracer and distributed tracing on. A golden file may start with {@code prop <key> = <value>} lines,
 * applied to the agent before the Module is created.
 *
 * <p>A file is compared line by line, in order, with what an update would write: the {@code prop} lines, then the
 * sorted lines of the snapshot. After a hand edit or a merge conflict, run the update:
 * {@code -Dmodules.golden.update=true} rewrites the files that differ (keeping their {@code prop} lines) instead.</p>
 */
public class ModuleGoldenUnitTest {

    private static final String PROP = "prop ";

    @Test
    public void everyCatalogModuleRegistersWhatItsGoldenFileSays() throws IOException {
        File root = CatalogRuns.goldenRoot();
        boolean update = Boolean.parseBoolean(System.getProperty("modules.golden.update", "false"));
        StringBuilder failures = new StringBuilder();
        Set<String> ids = new TreeSet<String>();

        for (CatalogRuns.Run run : CatalogRuns.builtin()) {
            ModuleCatalog.Entry e = run.entry();
            ids.add(e.id());
            File file = new File(root, e.id() + ".txt");
            boolean exists = file.isFile();
            List<String> golden = exists
                ? Files.readAllLines(file.toPath(), StandardCharsets.UTF_8) : Collections.<String>emptyList();
            List<String> written = new ArrayList<String>();
            for (Map.Entry<String, String> p : run.fileProps().entrySet()) {
                written.add(PROP + p.getKey() + " = " + p.getValue());
            }
            try {
                written.addAll(render(run));
            } catch (RuntimeException | Error ex) {
                failures.append(e.id()).append(": ").append(ex).append('\n');
                continue;
            }
            if (update) {
                if (!exists || !golden.equals(written)) {
                    file.getParentFile().mkdirs();
                    Files.write(file.toPath(), written, StandardCharsets.UTF_8);
                }
            } else if (!exists) {
                failures.append(e.id()).append(": no golden file ").append(file).append('\n');
            } else {
                List<String> diff = ModuleSnapshot.goldenDiff(golden, written);
                if (!diff.isEmpty()) {
                    failures.append(e.id()).append(": differs from ").append(file).append(" (- golden, + now):\n");
                    for (String d : diff) {
                        failures.append("  ").append(d).append('\n');
                    }
                }
            }
        }

        for (String id : goldenIds(root, root, new TreeSet<String>())) {
            if (!ids.contains(id)) {
                failures.append(id).append(": golden file without a catalog id\n");
            }
        }

        assertTrue(failures.toString(), failures.length() == 0);
    }

    private static List<String> render(CatalogRuns.Run run) {
        ModuleCatalog.Entry e = run.entry();
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(true).modules(e.id());
        for (Map.Entry<String, String> p : run.props().entrySet()) {
            b.prop(p.getKey(), p.getValue());
        }
        try (InstrumentFixture f = b.start()) {
            if (!f.createdModules().contains(e.id())) {
                throw new IllegalStateException("not created (created: " + f.createdModules() + ")");
            }
            if (f.configErrors() > 0) {
                throw new IllegalStateException(f.configErrors() + " config error(s), see the log");
            }
            return ModuleSnapshot.lines(f, e);
        }
    }

    @Test
    public void catalogRunsAreOnePerEntryWithPropLinesAndOptionalGroups() {
        List<CatalogRuns.Run> runs = CatalogRuns.builtin();
        List<String> ids = new ArrayList<String>();
        for (ModuleCatalog.Entry e : BuiltinModules.catalog().entries()) {
            ids.add(e.id());
        }
        List<String> runIds = new ArrayList<String>();
        for (CatalogRuns.Run r : runs) {
            runIds.add(r.entry().id());
            assertEquals(r.entry().id(), "yes", r.props().get(CatalogRuns.OPTIONAL_KEY));
        }
        assertEquals(ids, runIds);
        CatalogRuns.Run jms = null;
        for (CatalogRuns.Run r : runs) {
            if (r.entry().id().equals("jms")) {
                jms = r;
            }
        }
        assertNotNull("catalog entry jms", jms);
        assertEquals("yes", jms.props().get("jms.fetch.all"));
        assertEquals("yes", jms.fileProps().get("jms.fetch.all"));
        assertFalse(jms.fileProps().containsKey(CatalogRuns.OPTIONAL_KEY));
        assertEquals(jms.fileProps().size() + 1, jms.props().size());
    }

    private static Set<String> goldenIds(File root, File dir, Set<String> ids) {
        File[] files = dir.listFiles();
        if (files == null) {
            return ids;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                goldenIds(root, f, ids);
            } else if (f.getName().endsWith(".txt")) {
                String rel = root.toURI().relativize(f.toURI()).getPath();
                ids.add(rel.substring(0, rel.length() - 4));
            }
        }
        return ids;
    }
}
