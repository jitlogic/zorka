package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.NameCheck;
import com.jitlogic.zorka.instrument.test.support.NameCheck.NamesList;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Every attribute, prefix, attribute value and Trace Type that the golden files of the Modules carry is on the names
 * lists ({@code src/test/resources/names/}), apart from the Probes of the exemption files, which the leaves
 * {@code OTEL-HTTP}, {@code OTEL-DB} and {@code OTEL-OTHER} each delete when they have renamed theirs; and the page
 * {@code docs/install/common/names.md} agrees with {@code zorka.txt}. The rules are those of {@link NameCheck}.
 */
public class AttributeNamesUnitTest {

    private static final File BASEDIR = new File(System.getProperty("basedir", "."));
    private static final File NAMES = new File(BASEDIR, "src/test/resources/names");
    private static final File DOCS = new File(BASEDIR, "../../docs/install/common/names.md");

    private static List<String> read(File f) throws IOException {
        return Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
    }

    private static NamesList list(String name) throws IOException {
        return NameCheck.parse(name, read(new File(NAMES, name)));
    }

    private static Map<String, List<String>> golden() throws IOException {
        Map<String, List<String>> ret = new TreeMap<String, List<String>>();
        File root = CatalogRuns.goldenRoot();
        collect(root, root, ret);
        assertTrue("golden files under " + root, !ret.isEmpty());
        return ret;
    }

    private static void collect(File root, File dir, Map<String, List<String>> out) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                collect(root, f, out);
            } else if (f.getName().endsWith(".txt")) {
                out.put(root.toPath().relativize(f.toPath()).toString().replace(File.separatorChar, '/'), read(f));
            }
        }
    }

    /** Exemption files: every {@code *.txt} under {@code names/exempt/}; none is an empty list. */
    private static Map<String, List<String>> exemptions() throws IOException {
        Map<String, List<String>> ret = new TreeMap<String, List<String>>();
        File[] files = new File(NAMES, "exempt").listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".txt")) {
                    ret.put("exempt/" + f.getName(), read(f));
                }
            }
        }
        return ret;
    }

    @Test
    public void goldenFilesCarryOnlyListedNamesOutsideTheExemptions() throws IOException {
        List<String> findings = NameCheck.check(golden(), list("otel.txt"), list("zorka.txt"), exemptions(),
            TraceTypes.ALL);
        assertEquals("names not on names/otel.txt or names/zorka.txt (or exempted)", "", join(findings));
    }

    @Test
    public void namesPageAgreesWithZorkaList() throws IOException {
        NamesList otel = list("otel.txt");
        List<String> findings = NameCheck.checkDocs(read(DOCS), list("zorka.txt"), TraceTypes.ALL, otel.version());
        assertEquals("docs/install/common/names.md against names/zorka.txt", "", join(findings));
    }

    @Test
    public void seededListsHaveTheirHeaderAndEntries() throws IOException {
        NamesList otel = list("otel.txt");
        NamesList zorka = list("zorka.txt");
        assertEquals("1.37.0", otel.version());
        assertTrue(otel.entries("attributes").containsAll(Arrays.asList("url.path", "url.full", "db.system.name",
            "db.query.text", "db.operation.name", "messaging.system", "messaging.destination.name",
            "messaging.operation.name", "rpc.system", "rpc.method", "rpc.service", "graphql.operation.name",
            "graphql.operation.type", "code.function.name", "service.name", "thread.id", "thread.name")));
        assertTrue(zorka.entries("attributes").containsAll(Arrays.asList("component", "span.kind", "job.system",
            "job.name", "integration.endpoint", "integration.route", "mail.operation", "breaker.system",
            "breaker.name", "zorka.links", "zorka.links.dropped")));
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : new ArrayList<String>(lines)) {
            sb.append(sb.length() == 0 ? "" : "\n").append(l);
        }
        return sb.toString();
    }
}
