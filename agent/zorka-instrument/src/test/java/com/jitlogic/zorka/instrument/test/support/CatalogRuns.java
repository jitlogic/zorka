package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.BuiltinModules;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One run per entry of a Module Catalog, with the configuration properties that run needs: the single enumeration
 * the catalog-wide tests (golden, class loading safety, policy, fault injection) share, so a new catalog entry is
 * covered by all of them without editing them.
 *
 * <p>The properties of a run are the {@code prop <key> = <value>} lines at the start of the entry's golden file
 * ({@code src/test/resources/modules/<id>.txt}) plus {@code instrument.optional=yes} (all Optional Probe Groups on)
 * unless the file sets that key.</p>
 */
public final class CatalogRuns {

    /** Configuration key that switches Optional Probe Groups on. */
    public static final String OPTIONAL_KEY = "instrument.optional";

    private static final String PROP = "prop ";

    /** One catalog entry and the properties it runs with. */
    public static final class Run {
        private final ModuleCatalog.Entry entry;
        private final Map<String, String> fileProps;
        private final Map<String, String> props;

        Run(ModuleCatalog.Entry entry, Map<String, String> fileProps) {
            this.entry = entry;
            this.fileProps = Collections.unmodifiableMap(new LinkedHashMap<String, String>(fileProps));
            Map<String, String> all = new LinkedHashMap<String, String>(fileProps);
            if (!all.containsKey(OPTIONAL_KEY)) {
                all.put(OPTIONAL_KEY, "yes");
            }
            this.props = Collections.unmodifiableMap(all);
        }

        public ModuleCatalog.Entry entry() {
            return entry;
        }

        /** @return the {@code prop} lines of the golden file, in file order */
        public Map<String, String> fileProps() {
            return fileProps;
        }

        /** @return {@link #fileProps()} plus {@code instrument.optional=yes} unless the file sets it */
        public Map<String, String> props() {
            return props;
        }

        @Override
        public String toString() {
            return entry.id() + props;
        }
    }

    private CatalogRuns() {
    }

    /** @return the golden file directory: {@code ${basedir}/src/test/resources/modules} */
    public static File goldenRoot() {
        return new File(System.getProperty("basedir", "."), "src/test/resources/modules");
    }

    /** @return one run per entry of {@code BuiltinModules.catalog()}, in catalog order */
    public static List<Run> builtin() {
        return of(BuiltinModules.catalog(), goldenRoot());
    }

    /**
     * @param goldenRoot directory of golden files; a missing file means no {@code prop} lines
     * @return one run per entry of the catalog, in catalog order
     */
    public static List<Run> of(ModuleCatalog catalog, File goldenRoot) {
        List<Run> runs = new ArrayList<Run>();
        for (ModuleCatalog.Entry e : catalog.entries()) {
            runs.add(new Run(e, fileProps(new File(goldenRoot, e.id() + ".txt"))));
        }
        return runs;
    }

    /** @return the properties by Module id (for {@code ModuleLoadCheck}) */
    public static Map<String, Map<String, String>> propsById(List<Run> runs) {
        Map<String, Map<String, String>> ret = new LinkedHashMap<String, Map<String, String>>();
        for (Run r : runs) {
            ret.put(r.entry().id(), r.props());
        }
        return ret;
    }

    /** Parses the {@code prop} lines of a golden file; empty when the file does not exist. */
    private static Map<String, String> fileProps(File file) {
        Map<String, String> props = new LinkedHashMap<String, String>();
        if (!file.isFile()) {
            return props;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + file, e);
        }
        for (String line : lines) {
            if (!line.startsWith(PROP)) {
                continue;
            }
            String body = line.substring(PROP.length());
            int eq = body.indexOf('=');
            if (eq < 0) {
                throw new IllegalArgumentException("expected 'prop <key> = <value>': " + line + " in " + file);
            }
            props.put(body.substring(0, eq).trim(), body.substring(eq + 1).trim());
        }
        return props;
    }
}
