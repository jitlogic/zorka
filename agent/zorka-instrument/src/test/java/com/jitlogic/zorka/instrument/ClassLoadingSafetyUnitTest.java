package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.instrument.test.modules.ForNameTestModule;
import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import com.jitlogic.zorka.instrument.test.support.ClassLoadingCallScanner;
import com.jitlogic.zorka.instrument.test.support.ModuleLoadCheck;
import com.jitlogic.zorka.instrument.test.support.RecordingClassLoader;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Class loading safety rules of the Epic: Module constructors never load application classes. Catalogs are
 * constructed inside a class loader that sees only the JDK and the agent, as in production.
 */
public class ClassLoadingSafetyUnitTest {

    private static final String LOAD_CHECK = "com.jitlogic.zorka.instrument.test.support.ModuleLoadCheck";
    private static final String TEST_MODULES = "com.jitlogic.zorka.instrument.test.modules.TestModules";
    private static final String APP_CLASS = "com.example.fakeapp.FakeAppClass";

    /** What a load check run in a recording class loader recorded and reported. */
    private static final class Outcome {
        final List<String> recorded;
        final List<String> problems;

        Outcome(List<String> recorded, List<String> problems) {
            this.recorded = recorded;
            this.problems = problems;
        }
    }

    /** Runs the load check in a fresh recording class loader (also the context class loader), tracer off, then on. */
    @SuppressWarnings("unchecked")
    private static Outcome loadCheckInRecordingLoader(String catalogRef) throws Exception {
        return loadCheckInRecordingLoader(catalogRef, Collections.<String, Map<String, String>>emptyMap());
    }

    @SuppressWarnings("unchecked")
    private static Outcome loadCheckInRecordingLoader(String catalogRef, Map<String, Map<String, String>> props)
        throws Exception {
        RecordingClassLoader loader = new RecordingClassLoader();
        List<String> problems = new ArrayList<String>();
        ClassLoader old = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loader);
        try {
            Method run = loader.loadClass(LOAD_CHECK).getMethod("run", String.class, boolean.class, Map.class);
            problems.addAll((List<String>) run.invoke(null, catalogRef, false, props));
            problems.addAll((List<String>) run.invoke(null, catalogRef, true, props));
        } finally {
            Thread.currentThread().setContextClassLoader(old);
        }
        return new Outcome(loader.recorded(), problems);
    }

    @Test
    public void builtinModulesLoadNothingOutsideJdkAndAgent() throws Exception {
        Outcome o = loadCheckInRecordingLoader(BuiltinModules.class.getName() + "#catalog",
            CatalogRuns.propsById(CatalogRuns.builtin()));
        assertEquals(Collections.emptyList(), o.recorded);
        assertEquals(Collections.emptyList(), o.problems);
    }

    @Test
    public void wellBehavedModuleLoadsNothingOutsideJdkAndAgent() throws Exception {
        Outcome o = loadCheckInRecordingLoader(TEST_MODULES + "#good");
        assertEquals(Collections.emptyList(), o.recorded);
        assertEquals(Collections.emptyList(), o.problems);
    }

    @Test
    public void propertiesOfARunReachItsAgent() throws Exception {
        Map<String, Map<String, String>> props = new HashMap<String, Map<String, String>>();
        props.put("test/good", Collections.singletonMap("http.instrument.servlet", "yes"));
        Outcome o = loadCheckInRecordingLoader(TEST_MODULES + "#good", props);
        assertEquals(Collections.emptyList(), o.problems);
        assertEquals(Collections.emptyList(), o.recorded);
    }

    @Test
    public void propertyTheAgentDoesNotHoldIsReportedAsNotApplied() {
        java.util.Properties actual = new java.util.Properties();
        actual.setProperty("http.instrument.servlet", "no");
        Map<String, String> wanted = new java.util.LinkedHashMap<String, String>();
        wanted.put("http.instrument.servlet", "yes");   // held with another value
        wanted.put("instrument.optional", "yes");       // not held at all
        assertEquals(java.util.Arrays.asList("prop http.instrument.servlet not applied",
            "prop instrument.optional not applied"), ModuleLoadCheck.unappliedProps(wanted, actual));
        actual.setProperty("http.instrument.servlet", "yes");
        actual.setProperty("instrument.optional", "yes");
        assertEquals(Collections.emptyList(), ModuleLoadCheck.unappliedProps(wanted, actual));
    }

    @Test
    public void classForNameOfApplicationClassIsRecorded() throws Exception {
        Outcome o = loadCheckInRecordingLoader(TEST_MODULES + "#forname");
        assertEquals(Collections.singletonList(APP_CLASS), o.recorded);
    }

    @Test
    public void classLiteralOfApplicationClassIsRecorded() throws Exception {
        Outcome o = loadCheckInRecordingLoader(TEST_MODULES + "#literal");
        assertEquals(Collections.singletonList(APP_CLASS), o.recorded);
    }

    @Test
    public void mainCodeHasNoClassLookupCalls() throws Exception {
        assertEquals(Collections.emptyList(), ClassLoadingCallScanner.scan(root(BuiltinModules.class), ""));
    }

    @Test
    public void scannerFindsClassForNameInTestModule() throws Exception {
        List<String> calls = ClassLoadingCallScanner.scan(root(ForNameTestModule.class),
            "com/jitlogic/zorka/instrument/test/modules/ForNameTestModule");
        assertEquals(Collections.singletonList(
            ForNameTestModule.class.getName() + ".<init>: java.lang.Class.forName"), calls);
    }

    private static File root(Class<?> c) throws Exception {
        return new File(c.getProtectionDomain().getCodeSource().getLocation().toURI());
    }
}
