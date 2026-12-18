package com.jitlogic.zorka.instrument.test.parity;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.core.spy.plugins.ConstValProcessor;
import com.jitlogic.zorka.core.spy.plugins.StringFormatProcessor;
import com.jitlogic.zorka.core.spy.plugins.TraceAttrProcessor;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.Assert.*;

/** Unit tests of the parity harness pieces and of the harness itself, on the {@code paritytest/*} pair. */
public class ParityHarnessUnitTest {

    // ---- Explanations

    @Test
    public void parsesPropsLinesAndGroups() {
        Explanations e = Explanations.parse("a/b",
            "# comment\n\nprop http.params = yes\nprop auto.com.x. = a/b.bsh\n"
                + "- sdef X chain ENTER: a\n+ sdef X chain ENTER: b\n= because\n"
                + "- other\n= second\n");
        assertEquals("yes", e.props().get("http.params"));
        assertEquals("a/b.bsh", e.props().get("auto.com.x."));
        assertEquals("yes", e.sharedProps().get("http.params"));
        assertFalse(e.sharedProps().containsKey("auto.com.x."));
        assertEquals("a/b.bsh", e.bshOnlyProps().get("auto.com.x."));
        assertEquals(new LinkedHashSet<String>(Arrays.asList("- sdef X chain ENTER: a", "+ sdef X chain ENTER: b", "- other")),
            e.lines());
    }

    @Test
    public void groupWithoutExplanationIsFormatError() {
        assertFormatError("- a\n- b\n", "parity/x.txt:1:");
        assertFormatError("# c\n- a\n= ok\n+ b\n", "parity/x.txt:4:");
    }

    @Test
    public void emptyExplanationIsFormatError() {
        assertFormatError("- a\n=\n", "parity/x.txt:2:");
        assertFormatError("- a\n=   \n", "parity/x.txt:2:");
    }

    @Test
    public void explanationWithoutLinesIsFormatError() {
        assertFormatError("= why\n", "parity/x.txt:1:");
        assertFormatError("- a\n= why\n= again\n", "parity/x.txt:3:");
    }

    @Test
    public void unknownPrefixIsFormatError() {
        assertFormatError("prop a = b\n? what\n", "parity/x.txt:2:");
    }

    @Test
    public void propInsideOpenGroupAndMalformedPropAreFormatErrors() {
        assertFormatError("prop novalue\n", "parity/x.txt:1:");
        assertFormatError("- a\nprop a = b\n= why\n", "parity/x.txt:2:");
    }

    private static void assertFormatError(String text, String expectedPrefix) {
        try {
            Explanations.parse("x", text);
            fail("expected format error for: " + text);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith(expectedPrefix));
        }
    }

    // ---- ProcessorShape

    @Test
    public void rendersCoreProcessorByClassAndSortedFields() {
        String shape = ProcessorShape.render(new ConstValProcessor("LEVEL", "1"), new SymbolRegistry());
        assertEquals("ConstValProcessor{dst=\"LEVEL\", val=\"1\"}", shape);
    }

    @Test
    public void distinguishesArgumentsAndValueTypes() {
        SymbolRegistry sr = new SymbolRegistry();
        assertNotEquals(ProcessorShape.render(new ConstValProcessor("A", "1"), sr),
            ProcessorShape.render(new ConstValProcessor("A", "2"), sr));
        assertNotEquals(ProcessorShape.render(new ConstValProcessor("A", "1"), sr),
            ProcessorShape.render(new ConstValProcessor("A", 1), sr));
        assertEquals("ConstValProcessor{dst=\"A\", val=null}",
            ProcessorShape.render(new ConstValProcessor("A", null), sr));
        assertEquals("StringFormatProcessor{dstField=\"M\", expr=\"${A}\", len=-1}",
            ProcessorShape.render(new StringFormatProcessor("M", "${A}", -1), sr));
    }

    @Test
    public void closureLambdaAndInstrumentClassesAreCustom() {
        SymbolRegistry sr = new SymbolRegistry();
        SpyProcessor proxy = (SpyProcessor) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[]{SpyProcessor.class}, (o, m, a) -> a[0]);
        SpyProcessor lambda = rec -> rec;
        assertEquals("custom", ProcessorShape.render(proxy, sr));
        assertEquals("custom", ProcessorShape.render(lambda, sr));
        assertEquals("custom", ProcessorShape.render(new LocalProcessor(), sr));
    }

    private static class LocalProcessor implements SpyProcessor {
        @Override
        public Map<String, Object> process(Map<String, Object> record) {
            return record;
        }
    }

    @Test
    public void symbolIdsRenderAsNamesWhateverTheRegistrationOrder() {
        SymbolRegistry s1 = new SymbolRegistry();
        SymbolRegistry s2 = new SymbolRegistry();
        s1.symbolId("pt.a");
        s1.symbolId("pt.b");
        s2.symbolId("pt.b");
        s2.symbolId("pt.a");
        Map<String, String> attrs = new LinkedHashMap<String, String>();
        attrs.put("pt.a", "A");
        attrs.put("pt.b", "B");
        String r1 = ProcessorShape.render(new TraceAttrProcessor(s1, null, 1, "tr", attrs), s1);
        String r2 = ProcessorShape.render(new TraceAttrProcessor(s2, null, 1, "tr", attrs), s2);
        assertEquals(r1, r2);
        assertTrue(r1, r1.contains("pt.a") && r1.contains("pt.b") && r1.contains("traceId=\"tr\""));
        assertFalse(r1, r1.contains("log=") || r1.contains("tracer="));
    }

    @Test
    public void agentAttributeKeysAreDropped() {
        SymbolRegistry sr = new SymbolRegistry();
        Map<String, String> attrs = new LinkedHashMap<String, String>();
        attrs.put("local.pid", "x");
        attrs.put("local.host", "y");
        attrs.put("pt.keep", "z");
        String r = ProcessorShape.render(new TraceAttrProcessor(sr, null, 1, null, attrs), sr);
        assertFalse(r, r.contains("local."));
        assertTrue(r, r.contains("pt.keep"));
    }

    // ---- ParitySnapshot

    @Test
    public void diffCountsDuplicatesAndOrdersRemovedBeforeAdded() {
        List<String> bsh = Arrays.asList("b", "a", "a", "c");
        List<String> mod = Arrays.asList("c", "a", "d", "d");
        assertEquals(Arrays.asList("- a", "- b", "+ d", "+ d"), ParitySnapshot.diff(bsh, mod));
        assertTrue(ParitySnapshot.diff(bsh, bsh).isEmpty());
    }

    // ---- ParityHarness on the paritytest pair

    private static final String SELFTEST = "parity-selftest/";
    private static final String SAMPLE = "paritytest/sample";
    private static final String BASE = "paritytest/base";
    private static final String CLOSURE_LINE =
        "- sdef PT_SAMPLE chain SUBMIT: TimeDiffProcessor{rslt=\"T\", tstart=\"T1\", tstop=\"T2\"} | custom";
    private static final String BASE_EXPLAINED_LINE =
        "- sdef PT_BASE chain ENTER: ConstValProcessor{dst=\"LEVEL\", val=\"1\"}";

    private static ParityHarness harness(Function<String, String> source) {
        return new ParityHarness(ParityTestModules.catalog(), source);
    }

    private static Function<String, String> override(final String id, final String text) {
        final Function<String, String> base = ParityHarness.classpathSource(SELFTEST);
        return new Function<String, String>() {
            @Override
            public String apply(String i) {
                return i.equals(id) ? text : base.apply(i);
            }
        };
    }

    private static String checkedIn(String id) {
        return ParityHarness.classpathSource(SELFTEST).apply(id);
    }

    @Test
    public void checkedInExplanationsMakeBothResultsOk() {
        ParityHarness h = harness(ParityHarness.classpathSource(SELFTEST));
        ParityResult base = h.run(BASE);
        ParityResult sample = h.run(SAMPLE);
        assertTrue(base.message(), base.ok());
        assertTrue(sample.message(), sample.ok());
        assertEquals("", ParityHarness.report(h.runAll(Arrays.asList(BASE, SAMPLE))));
        // base's explained difference is in sample's diff, accepted through the inheritance
        assertTrue(sample.diff().toString(), sample.diff().contains(BASE_EXPLAINED_LINE));
        assertFalse(sample.unexplained().contains(BASE_EXPLAINED_LINE));
        assertTrue(sample.diff().contains(CLOSURE_LINE));
    }

    @Test
    public void closureLambdaAndReversedAttributeRegistrationMakeNoDiffLine() {
        ParityResult sample = harness(ParityHarness.classpathSource(SELFTEST)).run(SAMPLE);
        for (String line : sample.diff()) {
            assertFalse(line, line.contains("PT_ATTR_A") || line.contains("PT_ATTR_B"));
            assertFalse(line, line.contains("chain ENTER") && line.contains("PT_SAMPLE"));
        }
    }

    @Test
    public void attributeSymbolIdsDifferBetweenTheSides() {
        int[] bshIds = attrIds(false);
        int[] modIds = attrIds(true);
        assertTrue(bshIds[0] < bshIds[1]);
        assertTrue(modIds[0] > modIds[1]);
    }

    private static int[] attrIds(boolean moduleSide) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(ParityTestModules.catalog())
            .tracer(true).dtrace(true);
        if (moduleSide) {
            b.modules(BASE);
        }
        try (InstrumentFixture f = b.start()) {
            if (!moduleSide) {
                f.agent().getZorkaAgent().require(BASE + ".bsh");
            }
            assertEquals(0, f.configErrors());
            return new int[]{f.symbols().symbolId("pt.attr.a"), f.symbols().symbolId("pt.attr.b")};
        }
    }

    @Test
    public void removedGroupIsReportedAsUnexplained() {
        String text = checkedIn(SAMPLE);
        String without = text.replace(CLOSURE_LINE + "\n", "")
            .replaceAll("(?m)^\\+ sdef PT_SAMPLE.*\\n", "").replaceAll("(?m)^= the closure.*\\n", "");
        assertNotEquals(text, without);
        ParityResult r = harness(override(SAMPLE, without)).run(SAMPLE);
        assertFalse(r.ok());
        assertTrue(r.failures().toString(), r.failures().isEmpty());
        assertEquals(Arrays.asList(CLOSURE_LINE,
            "+ sdef PT_SAMPLE chain SUBMIT: TimeDiffProcessor{rslt=\"T\", tstart=\"T1\", tstop=\"T2\"} | "
                + "StringFormatProcessor{dstField=\"MSG\", expr=\"${A}\", len=-1}"), r.unexplained());
        assertTrue(r.message(), r.message().contains(CLOSURE_LINE + "\n"));
        assertTrue(r.message(), r.message().contains("\n= \n"));
    }

    @Test
    public void linesThatDoNotOccurAreReportedAsStale() {
        String extra = "- sdef NOT_THERE chain ENTER: x\n+ sdef NOT_THERE chain ENTER: y\n= nothing\n";
        ParityResult r = harness(override(SAMPLE, checkedIn(SAMPLE) + extra)).run(SAMPLE);
        assertFalse(r.ok());
        assertTrue(r.unexplained().toString(), r.unexplained().isEmpty());
        assertTrue(r.stale().toString(), r.stale().contains("- sdef NOT_THERE chain ENTER: x"));
        assertTrue(r.stale().toString(), r.stale().contains("+ sdef NOT_THERE chain ENTER: y"));
        assertEquals(2, r.stale().size());
        assertTrue(r.message(), r.message().contains("stale"));
    }

    @Test
    public void groupWithoutExplanationIsAFailureNamingFileAndLine() {
        String text = checkedIn(SAMPLE).replace("= the closure is replaced by spy.format\n", "");
        ParityResult r = harness(override(SAMPLE, text)).run(SAMPLE);
        assertFalse(r.ok());
        assertEquals(1, r.failures().size());
        assertTrue(r.failures().toString(), r.failures().get(0).startsWith("parity/paritytest/sample.txt:3:"));
    }

    @Test
    public void formatErrorInInheritedFileFailsTheDependent() {
        ParityResult r = harness(override(BASE, "- a\n")).run(SAMPLE);
        assertFalse(r.ok());
        assertTrue(r.failures().toString(), r.failures().get(0).startsWith("parity/paritytest/base.txt:1:"));
    }

    @Test
    public void missingScriptFailsTheRun() {
        ParityResult r = harness(ParityHarness.classpathSource(SELFTEST)).run("paritytest/noscript");
        assertFalse(r.ok());
        assertEquals(1, r.failures().size());
        assertTrue(r.failures().toString(),
            r.failures().get(0).contains("/com/jitlogic/zorka/scripts/paritytest/noscript.bsh"));
    }

    @Test
    public void idWithScriptButNotInCatalogFails() {
        ParityHarness h = new ParityHarness(com.jitlogic.zorka.api.ModuleCatalog.of(),
            ParityHarness.classpathSource(SELFTEST));
        ParityResult r = h.run(BASE);
        assertFalse(r.ok());
        assertTrue(r.failures().toString(), r.failures().get(0).contains("not a catalog id"));
    }

    @Test
    public void bshSideDefinesAgentAttrsWithoutLoadingJvm() {
        try (InstrumentFixture f = InstrumentFixture.builder().catalog(ParityTestModules.catalog())
            .tracer(true).dtrace(true).prop("agent.attrs.pt.env", "selftest").start()) {
            ParityHarness.defineScriptGlobals(f);
            Object attrs = f.agent().getZorkaAgent().get("_agent_attrs");
            assertEquals("selftest", ((Map<?, ?>) attrs).get("pt.env"));
            assertEquals(f.agent().getConfig().mapCfg("agent.attrs"), attrs);
            assertFalse(f.agent().getZorkaAgent().getLoadedScripts().contains("jvm.bsh"));
        }
    }

    @Test
    public void scriptUsingAgentAttrsHasNoDiff() {
        ParityResult r = harness(ParityHarness.classpathSource(SELFTEST)).run("paritytest/attrs");
        assertTrue(r.message(), r.ok());
        assertTrue(r.diff().toString(), r.diff().isEmpty());
    }
}
