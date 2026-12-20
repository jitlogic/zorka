package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.instrument.test.support.NameCheck;
import com.jitlogic.zorka.instrument.test.support.NameCheck.NamesList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The rules of {@link NameCheck}, over inline golden lines. */
public class NameCheckUnitTest {

    private static final List<String> TYPES = Arrays.asList("http", "db", "messaging");

    private static final NamesList OTEL = NameCheck.parse("otel.txt", Arrays.asList(
        "# OpenTelemetry semantic conventions 1.37.0",
        "",
        "[attributes]",
        "url.path",
        "db.system.name",
        "rpc.system",
        "[values]",
        "db.system.name=postgresql",
        "[metrics]",
        "jvm.memory.used"));

    private static final NamesList ZORKA = NameCheck.parse("zorka.txt", Arrays.asList(
        "[attributes]",
        "# zorka-specific",
        "component",
        "http.request.header.<key>",
        "[values]",
        "rpc.system=ejb",
        "[metrics]",
        "jvm.thread.started",
        "[zabbix]",
        "zorka.jvm"));

    private static String attrs(String entries, int type) {
        return "sdef %s chain ENTER: TraceAttrProcessor{attrs={" + entries + "}, traceId=\"<null>\", type=" + type + "}";
    }

    private static Map<String, List<String>> golden(String file, String... lines) {
        Map<String, List<String>> ret = new LinkedHashMap<String, List<String>>();
        ret.put(file, Arrays.asList(lines));
        return ret;
    }

    private static List<String> run(Map<String, List<String>> golden, Map<String, List<String>> exempt) {
        return NameCheck.check(golden, OTEL, ZORKA, exempt, TYPES);
    }

    private static List<String> run(String... lines) {
        return run(golden("a/b.txt", lines), Collections.<String, List<String>>emptyMap());
    }

    private static String probe(String name, String body) {
        return "sdef " + name + " chain ENTER: " + body;
    }

    private static String attrsOf(String probe, String entries, int type) {
        return String.format(attrs(entries, type), probe);
    }

    // ---------------------------------------------------------------------------------------------- attributes

    @Test
    public void listedAttributesPass() {
        assertEquals(Collections.emptyList(),
            run(attrsOf("P", "\"url.path\"=\"URI\", \"component\"=\"C\"", 1)));
    }

    @Test
    public void unknownAttributeIsReportedWithFileProbeAndName() {
        assertEquals(Arrays.asList("a/b.txt: P: attribute http.url"),
            run(attrsOf("P", "\"http.url\"=\"URI\", \"url.path\"=\"URI\"", 1)));
    }

    @Test
    public void attributesOfTraceBeginAndAsyncAttrAreChecked() {
        String begin = probe("B", "TraceBeginProcessor{componentAttr=\"component\", flags=264, "
            + "minimumTraceTime=1000000000L, threadIdAttr=\"tid\", threadNameAttr=\"thread.name\", traceName=\"http\"}");
        String async = probe("A", "AsyncAttrProcessor{attrName=\"async.thing\", keyField=\"K\", srcField=\"S\"}");
        assertEquals(Arrays.asList("a/b.txt: A: attribute async.thing", "a/b.txt: B: attribute thread.name",
            "a/b.txt: B: attribute tid"), run(begin, async));
    }

    @Test
    public void formatValuesWithBracesDoNotHideLaterEntries() {
        assertEquals(Arrays.asList("a/b.txt: P: attribute z.last"),
            run(attrsOf("P", "\"url.path\"=\"${REQ.method} ${REQ.uri}\", \"z.last\"=\"X\"", 2)));
    }

    // -------------------------------------------------------------------------------------------------- prefixes

    @Test
    public void prefixMatchesAKeyTemplate() {
        String ok = probe("P", "ProcAttrProcessor{flags=1, path=[], prefix=\"http.request.header.\", src=\"H\"}");
        String ac = probe("Q", "LogicalFilterProcessor{mode=0, processors=[AttrCopyProcessor{path=[], spec=AttrCopy{"
            + "ctxHeaders=true, excludes=[], ignoreCase=true, includes=[], maxLen=256, mode=FIRST_INDEXED, "
            + "namesAttr=\"headerNames\", path=[], prefix=\"http.request.header.\", queryKey=null, shape=NAMED, "
            + "src=\"REQ\", valuesMethod=\"getHeaders\"}, warned=false}]}");
        assertEquals(Collections.emptyList(), run(ok, ac));
    }

    @Test
    public void unknownAndEmptyPrefixesAreReported() {
        String procAttr = probe("P", "ProcAttrProcessor{flags=1, path=[], prefix=\"message.header.in.\", src=\"H\"}");
        String copy = probe("Q", "AttrCopyProcessor{path=[], spec=AttrCopy{ctxHeaders=false, excludes=[], "
            + "ignoreCase=false, includes=[], maxLen=256, mode=FIRST, namesAttr=null, path=[], prefix=\"\", "
            + "queryKey=null, shape=MAP, src=\"REQ\", valuesMethod=null}, warned=false}");
        assertEquals(Arrays.asList("a/b.txt: P: prefix \"message.header.in.\"", "a/b.txt: Q: prefix \"\""),
            run(procAttr, copy));
    }

    @Test
    public void prefixIsFoundWhateverFollowsIt() {
        String later = probe("P", "ProcAttrProcessor{flags=1, path=[], prefix=\"x.y.\", suffix=\"s\", src=\"H\"}");
        String copy = probe("Q", "AttrCopyProcessor{path=[], spec=AttrCopy{ignoreCase=false, prefix=\"z.\", "
            + "shape=MAP, src=\"REQ\"}, warned=false}");
        assertEquals(Arrays.asList("a/b.txt: P: prefix \"x.y.\"", "a/b.txt: Q: prefix \"z.\""), run(later, copy));
    }

    @Test
    public void nullPrefixIsReportedLikeAnEmptyOne() {
        String nul = probe("P", "ProcAttrProcessor{flags=1, path=[], prefix=null, src=\"H\"}");
        assertEquals(Arrays.asList("a/b.txt: P: prefix \"\""), run(nul));
    }

    // --------------------------------------------------------------------------------------------------- metrics

    private static String metric(String kind, String name, String zabbix, String labels) {
        return "metric " + kind + " " + name + " unit=1 zabbix=" + zabbix + " labels=" + labels + " group=-";
    }

    @Test
    public void listedMetricWithListedLabelsAndNoFamilyPasses() {
        assertEquals(Collections.emptyList(), run(
            metric("gauge", "jvm.memory.used", "-", "url.path,component"),
            metric("counter", "jvm.thread.started", "-", "")));
    }

    @Test
    public void unknownMetricIsReportedWithFileAndModule() {
        assertEquals(Arrays.asList("a/b.txt: a/b: metric jvm.memory.max"),
            run(metric("gauge", "jvm.memory.max", "-", "")));
    }

    @Test
    public void labelsOfAMetricAreAttributes() {
        assertEquals(Arrays.asList("a/b.txt: a/b: attribute pool.id"),
            run(metric("gauge", "jvm.memory.used", "-", "url.path,pool.id")));
    }

    @Test
    public void zabbixFamilyMissingFromTheZabbixSectionIsReportedAsAZabbixFamily() {
        assertEquals(Arrays.asList("a/b.txt: a/b: zabbix family fixture.calls"),
            run(metric("call", "jvm.memory.used", "fixture.calls", "")));
        assertEquals(Collections.emptyList(), run(metric("call", "jvm.memory.used", "zorka.jvm", "")));
    }

    @Test
    public void aMetricNameIsNotAnAttributeAndAnAttributeIsNotAMetric() {
        assertEquals(Arrays.asList("a/b.txt: a/b: attribute jvm.thread.started", "a/b.txt: a/b: metric url.path"),
            run(metric("gauge", "url.path", "-", "jvm.thread.started")));
    }

    @Test
    public void gaugeSetLineGivesItsFamilyAndInstanceLabel() {
        assertEquals(Arrays.asList("a/b.txt: a/b: attribute fixture.pool.name", "a/b.txt: a/b: zabbix family fixture.pool"),
            run("gaugeset fixture.pool instance=fixture.pool.name group=fixture.pool"));
        assertEquals(Collections.emptyList(), run("gaugeset zorka.jvm instance=url.path group=-"));
        assertEquals(Collections.emptyList(), run("gaugeset - instance=component group=x"));
    }

    // ---------------------------------------------------------------------------------------------------- values

    @Test
    public void technologyValueMustBeListed() {
        assertEquals(Arrays.asList("a/b.txt: P: value db.system.name=h2"),
            run(attrsOf("P", "\"db.system.name\"=\"h2\"", 2), attrsOf("P", "\"db.system.name\"=\"postgresql\"", 2)));
    }

    @Test
    public void valuesFromZorkaListPassAndNonConstantsAreIgnored() {
        assertEquals(Collections.emptyList(), run(
            attrsOf("P", "\"rpc.system\"=\"ejb\"", 2),
            attrsOf("P", "\"db.system.name\"=\"${A.b}\"", 2),
            attrsOf("P", "\"db.system.name\"=\"DBSYS\"", 1)));
    }

    // ----------------------------------------------------------------------------------------------- Trace Types

    @Test
    public void traceTypeOutsideTheGivenOnesIsReported() {
        String ok = probe("P", "TraceBeginProcessor{componentAttr=\"component\", flags=264, minimumTraceTime=1L, "
            + "threadIdAttr=\"component\", threadNameAttr=\"component\", traceName=\"db\"}");
        String bad = probe("Q", "TraceBeginProcessor{componentAttr=\"component\", flags=264, minimumTraceTime=1L, "
            + "threadIdAttr=\"component\", threadNameAttr=\"component\", traceName=\"rest\"}");
        assertEquals(Arrays.asList("a/b.txt: Q: trace-type rest"), run(ok, bad));
    }

    @Test
    public void asyncTraceTypesAreChecked() {
        String begin = probe("A", "AsyncBeginProcessor{keyField=\"K\", traceType=\"camel\"}");
        String resume = probe("R", "ResumeProcessor{keyField=\"K\", substitute=false, traceType=\"http\"}");
        assertEquals(Arrays.asList("a/b.txt: A: trace-type camel"), run(begin, resume));
    }

    // ------------------------------------------------------------------------------------------------ exemptions

    private static Map<String, List<String>> exempt(String... lines) {
        Map<String, List<String>> ret = new LinkedHashMap<String, List<String>>();
        ret.put("exempt/leaf.txt", Arrays.asList(lines));
        return ret;
    }

    @Test
    public void exemptProbeWithFindingsPassesInEveryGoldenFile() {
        Map<String, List<String>> g = golden("a.txt", attrsOf("OLD_PROBE", "\"http.url\"=\"U\"", 1));
        g.put("b/c.txt", Arrays.asList(attrsOf("OLD_PROBE", "\"x.y\"=\"U\"", 1), attrsOf("NEW_PROBE", "\"q\"=\"U\"", 1)));
        assertEquals(Arrays.asList("b/c.txt: NEW_PROBE: attribute q"),
            run(g, exempt("# the leaf deletes this", "", "OLD_PROBE")));
    }

    @Test
    public void exemptModuleIdSkipsLinesOfNoProbe() {
        Map<String, List<String>> g = golden("servers/wls.txt",
            "trigger TraceBeginProcessor{componentAttr=\"component\", threadIdAttr=\"component\", "
                + "threadNameAttr=\"component\", "
                + "traceName=\"ejb\"}",
            attrsOf("WLS_X", "\"q\"=\"U\"", 1));
        assertEquals(Arrays.asList("servers/wls.txt: WLS_X: attribute q"), run(g, exempt("servers/wls")));
        assertTrue(run(g, Collections.<String, List<String>>emptyMap()).contains("servers/wls.txt: servers/wls: trace-type ejb"));
    }

    @Test
    public void exemptionMatchingNoGoldenLineIsStale() {
        Map<String, List<String>> g = golden("a.txt", attrsOf("P", "\"url.path\"=\"U\"", 1));
        assertEquals(Arrays.asList("exempt/leaf.txt: stale exemption GONE_PROBE",
            "exempt/leaf.txt: stale exemption servers/gone"), run(g, exempt("GONE_PROBE", "servers/gone", "P")));
    }

    @Test
    public void moduleExemptionIsStaleWhenTheModuleHasOnlyProbeLines() {
        Map<String, List<String>> g = golden("servers/wls.txt", attrsOf("P", "\"url.path\"=\"U\"", 1));
        assertEquals(Arrays.asList("exempt/leaf.txt: stale exemption servers/wls"), run(g, exempt("servers/wls")));
    }

    @Test
    public void moduleExemptionHoldsWhileTheModuleHasALineOutsideAnyProbe() {
        Map<String, List<String>> g = golden("servers/wls.txt", attrsOf("P", "\"url.path\"=\"U\"", 1),
            "ENTER: TraceBeginProcessor{componentAttr=\"component\", traceName=\"t\"}");
        assertEquals(Collections.emptyList(), run(g, exempt("servers/wls")));
    }

    // ----------------------------------------------------------------------------------------------- both lists

    @Test
    public void nameInBothListsIsReported() {
        NamesList zorka = NameCheck.parse("zorka.txt", Arrays.asList("[attributes]", "url.path", "x", "[values]",
            "db.system.name=postgresql"));
        List<String> out = NameCheck.check(Collections.<String, List<String>>emptyMap(), OTEL, zorka,
            Collections.<String, List<String>>emptyMap(), TYPES);
        assertEquals(Arrays.asList("otel.txt+zorka.txt: [attributes] url.path is in both lists",
            "otel.txt+zorka.txt: [values] db.system.name=postgresql is in both lists"), out);
    }

    // ------------------------------------------------------------------------------------------------- parsing

    @Test
    public void headerVersionIsExposed() {
        assertEquals("1.37.0", OTEL.version());
        assertEquals(null, ZORKA.version());
        assertEquals(Arrays.asList("url.path", "db.system.name", "rpc.system"), new ArrayList<String>(OTEL.entries("attributes")));
    }

    @Test
    public void unknownSectionNamesFileAndLine() {
        try {
            NameCheck.parse("x.txt", Arrays.asList("[attributes]", "a", "[bogus]"));
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("x.txt:3:"));
        }
    }

    @Test
    public void entryBeforeAnySectionNamesFileAndLine() {
        try {
            NameCheck.parse("x.txt", Arrays.asList("# c", "", "oops"));
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("x.txt:3:"));
        }
    }

    // ---------------------------------------------------------------------------------------------------- docs

    private static List<String> page(String attrs, String values, String zabbix, String types, String version) {
        return Arrays.asList(
            "---", "title: \"Names\"", "---", "",
            "Names of semconv " + version + ".", "",
            "## Attributes", "", attrs, "",
            "## Attribute values", "", values, "",
            "## Metrics", "", "* `jvm.thread.started`: threads started", "",
            "## Zabbix key families", "", zabbix, "",
            "## Trace Types", "", types, "");
    }

    private static final String GOOD_ATTRS = "* `component`: the Trace Type\n* `http.request.header.<key>`: header";

    private static List<String> lines(String... blocks) {
        List<String> ret = new ArrayList<String>();
        for (String b : blocks) {
            ret.addAll(Arrays.asList(b.split("\n")));
        }
        return ret;
    }

    private static List<String> docs(String attrs, String values, String zabbix, String types, String version) {
        return NameCheck.checkDocs(lines(String.join("\n", page(attrs, values, zabbix, types, version))), ZORKA,
            TYPES, "1.37.0");
    }

    @Test
    public void consistentPagePasses() {
        assertEquals(Collections.emptyList(), docs(GOOD_ATTRS, "* `rpc.system=ejb`: x", "* `zorka.jvm`: x",
            "* `http`: a\n* `db`: b\n* `messaging`: c", "1.37.0"));
    }

    @Test
    public void bulletMissingFromAndExtraToZorkaListAreReported() {
        List<String> out = docs("* `component`: x\n* `extra.attr`: y", "* `rpc.system=ejb`: x", "* `zorka.jvm`: x",
            "* `http`: a\n* `db`: b\n* `messaging`: c", "1.37.0");
        assertEquals(Arrays.asList("names.md: ## Attributes: extra extra.attr",
            "names.md: ## Attributes: missing http.request.header.<key>"), out);
    }

    @Test
    public void metricsBulletsMustEqualTheMetricsOfTheZorkaList() {
        List<String> lines = new ArrayList<String>(page(GOOD_ATTRS, "* `rpc.system=ejb`: x", "* `zorka.jvm`: x",
            "* `http`: a\n* `db`: b\n* `messaging`: c", "1.37.0"));
        lines.remove("* `jvm.thread.started`: threads started");
        assertEquals(Arrays.asList("names.md: ## Metrics: missing jvm.thread.started"),
            NameCheck.checkDocs(lines(String.join("\n", lines)), ZORKA, TYPES, "1.37.0"));
    }

    @Test
    public void traceTypeBulletsMustEqualTheGivenTypes() {
        List<String> out = docs(GOOD_ATTRS, "* `rpc.system=ejb`: x", "* `zorka.jvm`: x", "* `http`: a\n* `rest`: b",
            "1.37.0");
        assertEquals(Arrays.asList("names.md: ## Trace Types: extra rest", "names.md: ## Trace Types: missing db",
            "names.md: ## Trace Types: missing messaging"), out);
    }

    @Test
    public void pageMustNameTheSemconvVersionAndHaveAllSections() {
        List<String> out = docs(GOOD_ATTRS, "* `rpc.system=ejb`: x", "* `zorka.jvm`: x",
            "* `http`: a\n* `db`: b\n* `messaging`: c", "1.36.0");
        assertEquals(Arrays.asList("names.md: does not name the semconv version 1.37.0"), out);
        List<String> none = NameCheck.checkDocs(Arrays.asList("# Names", "1.37.0"), ZORKA, TYPES, "1.37.0");
        assertTrue(none.toString(), none.contains("names.md: no section ## Metrics"));
    }
}
