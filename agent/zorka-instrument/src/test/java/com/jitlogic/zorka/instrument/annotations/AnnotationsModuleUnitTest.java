package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The Module itself: when it is created, what it instruments, its switch and its class filter; {@code @TracePoint}. */
public class AnnotationsModuleUnitTest extends AnnotationsTestBase {

    /** Leaves only the methods with a spy definition in the Call Tree. */
    private static final String[] NOTHING_TRACED = {"tracer.exclude", "com.example.annotatedapp.**"};

    private static boolean created(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules("init");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        try (InstrumentFixture f = b.start()) {
            return f.createdModules().contains("annotations");
        }
    }

    @Test
    public void initCreatesTheModuleUnlessSwitchedOff() {
        assertTrue(created());
        assertFalse(created("annotations.instrument", "no"));
    }

    @Test
    public void tracePointPutsTheMethodInTheCallTree() {
        start(NOTHING_TRACED);
        traced("TracePoints", "marked");
        assertEquals(Collections.singletonList("marked"), methods(onlySpan("outer")));
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void tracePointOnAClassCoversItsPublicMethods() {
        start(NOTHING_TRACED);
        traced("TracePoints", "wholeClass");
        assertEquals(Arrays.asList("visible", "shared"), methods(onlySpan("outer")));
    }

    @Test
    public void anyAnnotationPutsTheMethodInTheCallTree() {
        start(NOTHING_TRACED);
        traced("Failures", "untraced", "OK");
        traced("Failures", "onlyIgnoring", "OK");
        traced("Attrs", "nowhere");
        assertEquals(Collections.singletonList("untraced"), methods(spans("outer").get(0)));
        assertEquals(Collections.singletonList("onlyIgnoring"), methods(spans("outer").get(1)));
        assertEquals(Collections.singletonList("nowhere"), methods(spans("outer").get(2)));
        traced("Mistakes$Alone", "wrong");
        assertEquals("not one with a mistake", Collections.emptyList(), methods(spans("outer").get(3)));
    }

    @Test
    public void classesAreNotChangedWhenThereIsNothingToDo() {
        start(false);
        assertNull("only @TracePoint, tracer off", transform("TracePoints"));
        assertNull("@Trace and @Failure, tracer off", transform("Failures"));
    }

    @Test
    public void switchedOffChangesNoClassAlsoWhenTheModuleIsListed() {
        start("annotations.instrument", "no", "tracer.exclude", "com.example.annotatedapp.**");
        assertTrue(f.createdModules().contains("annotations"));
        assertNull(transform("TracePoints"));
        assertNull(transform("TracePoints$Whole"));
        assertNull(transform("Traces"));
        assertNull(transform("Metered"));
        assertNull(transform("Mistakes"));
        assertEquals("not even checked", Collections.emptyList(), warnings());
    }

    @Test
    public void excludedClassesAreIgnored() {
        String tracer = "com.example.annotatedapp.**";
        String[][] cases = {
            {"com.example.annotatedapp.TracePoints", "yes", "no"},
            {"com.example.annotatedapp.*", "yes", "no"},
            {"com.example.annotatedapp.**", "yes", "yes"},
            {"com.example.*", "no", "no"},
            {"com.other.**, com.example.**", "yes", "yes"},
            {"TracePoints", "no", "no"},
            {"~.*\\$Whole", "no", "yes"},
        };
        for (String[] c : cases) {
            start("annotations.exclude", c[0], "tracer.exclude", tracer);
            assertEquals(c[0], c[1].equals("yes"), transform("TracePoints") == null);
            assertEquals(c[0], c[2].equals("yes"), transform("TracePoints$Whole") == null);
            try {
                stopAgent();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Test
    public void malformedExclusionIsReportedAndTheOthersApply() {
        start("annotations.exclude", "~(, com.example.annotatedapp.TracePoints",
            "tracer.exclude", "com.example.annotatedapp.**");
        assertEquals(1, warnings().size());
        assertTrue(warnings().get(0), warnings().get(0).startsWith("annotations.exclude: pattern '~(' is ignored: "));
        assertNull(transform("TracePoints"));
        assertNotNull(transform("TracePoints$Whole"));
    }
}
