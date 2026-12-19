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
 * <p>With {@code -Dmodules.golden.update=true} the files are rewritten (keeping their {@code prop} lines) instead.</p>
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
            List<String> expected = new ArrayList<String>();
            boolean exists = file.isFile();
            if (exists) {
                for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                    if (!line.startsWith(PROP) && !line.trim().isEmpty()) {
                        expected.add(line);
                    }
                }
            }
            List<String> actual;
            try {
                actual = render(run);
            } catch (RuntimeException | Error ex) {
                failures.append(e.id()).append(": ").append(ex).append('\n');
                continue;
            }
            if (update) {
                List<String> out = new ArrayList<String>();
                for (Map.Entry<String, String> p : run.fileProps().entrySet()) {
                    out.add(PROP + p.getKey() + " = " + p.getValue());
                }
                out.addAll(actual);
                file.getParentFile().mkdirs();
                Files.write(file.toPath(), out, StandardCharsets.UTF_8);
            } else if (!exists) {
                failures.append(e.id()).append(": no golden file ").append(file).append('\n');
            } else {
                Collections.sort(expected);
                List<String> diff = ModuleSnapshot.diff(expected, actual);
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
        CatalogRuns.Run http = null;
        for (CatalogRuns.Run r : runs) {
            if (r.entry().id().equals("http")) {
                http = r;
            }
        }
        assertNotNull("catalog entry http", http);
        assertEquals("yes", http.props().get("http.instrument.servlet"));
        assertEquals("yes", http.fileProps().get("http.instrument.servlet"));
        assertFalse(http.fileProps().containsKey(CatalogRuns.OPTIONAL_KEY));
        assertEquals(http.fileProps().size() + 1, http.props().size());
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
