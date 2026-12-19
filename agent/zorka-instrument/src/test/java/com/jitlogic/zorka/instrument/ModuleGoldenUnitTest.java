package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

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
        File root = new File(System.getProperty("basedir", "."), "src/test/resources/modules");
        boolean update = Boolean.parseBoolean(System.getProperty("modules.golden.update", "false"));
        StringBuilder failures = new StringBuilder();
        Set<String> ids = new TreeSet<String>();

        for (ModuleCatalog.Entry e : BuiltinModules.catalog().entries()) {
            ids.add(e.id());
            File file = new File(root, e.id() + ".txt");
            List<String> props = new ArrayList<String>();
            List<String> expected = new ArrayList<String>();
            boolean exists = file.isFile();
            if (exists) {
                for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                    if (line.startsWith(PROP)) {
                        props.add(line);
                    } else if (!line.trim().isEmpty()) {
                        expected.add(line);
                    }
                }
            }
            List<String> actual;
            try {
                actual = render(e, props);
            } catch (RuntimeException | Error ex) {
                failures.append(e.id()).append(": ").append(ex).append('\n');
                continue;
            }
            if (update) {
                List<String> out = new ArrayList<String>(props);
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

    private static List<String> render(ModuleCatalog.Entry e, List<String> propLines) {
        Map<String, String> props = new LinkedHashMap<String, String>();
        for (String line : propLines) {
            String body = line.substring(PROP.length());
            int eq = body.indexOf('=');
            if (eq < 0) {
                throw new IllegalArgumentException("expected 'prop <key> = <value>': " + line);
            }
            props.put(body.substring(0, eq).trim(), body.substring(eq + 1).trim());
        }
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).dtrace(true).modules(e.id());
        for (Map.Entry<String, String> p : props.entrySet()) {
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
