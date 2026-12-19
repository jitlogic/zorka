package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.ModuleLoadCheck;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class ModuleLoadUnitTest {

    private static final String TEST_MODULES = "com.jitlogic.zorka.instrument.test.modules.TestModules";

    private static final Map<String, Map<String, String>> NO_PROPS = Collections.emptyMap();

    private static Map<String, Map<String, String>> builtinProps() {
        return CatalogRuns.propsById(CatalogRuns.builtin());
    }

    @Test
    public void builtinCatalogLoadsWithoutProblems() {
        assertEquals("[]", ModuleLoadCheck.run(BuiltinModules.class.getName() + "#catalog", false, builtinProps()).toString());
        assertEquals("[]", ModuleLoadCheck.run(BuiltinModules.class.getName() + "#catalog", true, builtinProps()).toString());
    }

    @Test
    public void goodModuleLoadsWithoutProblems() {
        assertEquals("[]", ModuleLoadCheck.run(TEST_MODULES + "#good", false, NO_PROPS).toString());
        assertEquals("[]", ModuleLoadCheck.run(TEST_MODULES + "#good", true, NO_PROPS).toString());
    }

    @Test
    public void failingModuleIsReportedByItsId() {
        for (boolean tracer : new boolean[]{false, true}) {
            List<String> problems = ModuleLoadCheck.run(TEST_MODULES + "#failing", tracer, NO_PROPS);
            assertEquals(problems.toString(), 1, problems.size());
            assertTrue(problems.get(0), problems.get(0).startsWith("test/failing (tracer " + (tracer ? "on" : "off") + "): "));
            assertTrue(problems.get(0), problems.get(0).contains("not created"));
        }
    }

    @Test
    public void wholeCatalogIsAlsoLoadedTogether() {
        List<String> problems = ModuleLoadCheck.run(TEST_MODULES + "#catalog", false, NO_PROPS);
        // forname and literal are fine here (the application class is on the class path): only failing fails
        assertTrue(problems.toString(), problems.contains("test/failing (all): not created"));
        for (String p : problems) {
            assertTrue(p, p.startsWith("test/failing") || p.startsWith("* (all)"));
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void malformedCatalogReferenceIsRejected() {
        ModuleLoadCheck.run("nohash", false, NO_PROPS);
    }
}
