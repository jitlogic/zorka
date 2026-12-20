package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Golden cases of fixture Modules: what the Modules register per configuration is compared with
 * {@code src/test/resources/fixtures/<dir>/<case>.txt}, in the format of the golden files (leading
 * {@code prop <key> = <value>} lines configure the agent; {@code -Dmodules.golden.update=true} rewrites the files).
 */
public final class FixtureGolden {

    private static final String PROP = "prop ";

    private FixtureGolden() {
    }

    private static File root(String dir) {
        return new File(System.getProperty("basedir", "."), "src/test/resources/fixtures/" + dir);
    }

    /**
     * Runs the case's Modules (comma separated ids of the catalog; the first one is the snapshot's subject) with the
     * case file's properties, compares the snapshot with the file and then calls {@code more} with the running agent.
     */
    public static void check(String dir, ModuleCatalog catalog, String name, String modules,
                             Consumer<InstrumentFixture> more) throws IOException {
        File file = new File(root(dir), name + ".txt");
        List<String> expected = new ArrayList<String>();
        List<String> props = new ArrayList<String>();
        if (file.isFile()) {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                if (line.startsWith(PROP)) {
                    props.add(line);
                } else if (!line.trim().isEmpty()) {
                    expected.add(line);
                }
            }
        }
        InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(catalog).modules(modules.split(","));
        for (String p : props) {
            int eq = p.indexOf(" = ");
            b.prop(p.substring(PROP.length(), eq), p.substring(eq + 3));
        }
        try (InstrumentFixture f = b.start()) {
            assertEquals("config errors", 0, f.configErrors());
            ModuleCatalog.Entry first = null;
            for (ModuleCatalog.Entry e : catalog.entries()) {
                if (e.id().equals(modules.split(",")[0])) {
                    first = e;
                }
            }
            List<String> actual = ModuleSnapshot.lines(f, first);
            if (Boolean.parseBoolean(System.getProperty("modules.golden.update", "false"))) {
                List<String> out = new ArrayList<String>(props);
                out.addAll(actual);
                file.getParentFile().mkdirs();
                Files.write(file.toPath(), out, StandardCharsets.UTF_8);
            } else {
                assertTrue(file + " missing", file.isFile());
                Collections.sort(expected);
                assertEquals(name + " differs from its fixture file (- file, + now): "
                    + ModuleSnapshot.diff(expected, actual), Collections.<String>emptyList(),
                    ModuleSnapshot.diff(expected, actual));
            }
            more.accept(f);
        }
    }
}
