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
 * {@code prop <key> = <value>} lines configure the agent). A file is compared line by line, in order, with what an
 * update would write; after a hand edit or a merge conflict, run the update: {@code -Dmodules.golden.update=true}
 * rewrites the files that differ.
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
        List<String> golden = file.isFile()
            ? Files.readAllLines(file.toPath(), StandardCharsets.UTF_8) : Collections.<String>emptyList();
        List<String> props = new ArrayList<String>();
        for (String line : golden) {
            if (line.startsWith(PROP)) {
                props.add(line);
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
            List<String> written = new ArrayList<String>(props);
            written.addAll(ModuleSnapshot.lines(f, first));
            if (Boolean.parseBoolean(System.getProperty("modules.golden.update", "false"))) {
                if (!file.isFile() || !golden.equals(written)) {
                    file.getParentFile().mkdirs();
                    Files.write(file.toPath(), written, StandardCharsets.UTF_8);
                }
            } else {
                assertTrue(file + " missing", file.isFile());
                List<String> diff = ModuleSnapshot.goldenDiff(golden, written);
                assertEquals(name + " differs from its fixture file (- file, + now): " + diff,
                    Collections.<String>emptyList(), diff);
            }
            more.accept(f);
        }
    }
}
