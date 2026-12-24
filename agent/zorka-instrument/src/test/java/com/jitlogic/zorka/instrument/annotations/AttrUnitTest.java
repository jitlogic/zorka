package com.jitlogic.zorka.instrument.annotations;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@code @Attr} to {@code TRACE} and {@code SPAN}: what is recorded, where, and when it is read. */
public class AttrUnitTest extends AnnotationsTestBase {

    @Test
    public void valuesWithoutExpressionKeepTheirType() {
        start();
        traced("Attrs", "raw", 1, 2L, 0.5, true, "text", 'c', Arrays.asList("x", 3));
        assertEquals(map("i", 1, "l", 2L, "d", 0.5, "b", true, "s", "text", "c", "c", "o", "[x, 3]"), attrs("raw"));
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void nullIsNotRecorded() {
        start();
        traced("Attrs", "raw", 1, 2L, 0.5, true, null, 'c', null);
        assertEquals(map("i", 1, "l", 2L, "d", 0.5, "b", true, "c", "c"), attrs("raw"));
        traced("Attrs", "nothing");
        assertEquals(map(), attrs(method(spans("outer").get(1), "nothing")));
    }

    @Test
    public void eachParameterHasItsOwnArg() {
        start();
        traced("Attrs", "wide", 1L, 2.0, new Order("o1", "NEW"), 4, "five");
        assertEquals(map("third", "o1/NEW", "fifth", "five-4"), attrs("wide"));
    }

    @Test
    public void afterAReturnTheResultIsRecordedAndNoError() {
        start();
        assertEquals(3, traced("Attrs", "divide", 6, 2));
        Map<String, Object> attrs = attrs("divide");
        String took = (String) attrs.remove("took");
        assertTrue(took, Double.parseDouble(took) > 0 && Double.parseDouble(took) < 10000);
        assertEquals(map("result.raw", 3, "result.text", "3 of 6", "outcome", "3", "both", "3/none", "arg", "6",
            "constant", "always"), attrs);
    }

    @Test
    public void afterAnExceptionTheErrorIsRecordedAndNoNullForTheResult() {
        start();
        try {
            traced("Attrs", "divide", 6, 0);
            fail("6 / 0");
        } catch (ArithmeticException e) {
            // the application's
        }
        Map<String, Object> attrs = attrs("divide");
        assertTrue(attrs.toString(), attrs.remove("took") instanceof String);
        assertEquals(map("failure", "/ by zero", "outcome", "/ by zero", "both", "none// by zero", "arg", "6",
            "constant", "always"), attrs);
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void objectsAreRecordedAsTextAtOnce() {
        start();
        traced("Attrs", "list", new Order("o1", "NEW"));
        assertEquals(map("list", "[a, b]"), attrs("list"));
    }

    @Test
    public void valuesOfParametersAreReadBeforeTheMethodRuns() {
        start();
        traced("Attrs", "change", new Order("o1", "NEW"));
        assertEquals(map("order", "Order(o1,NEW)", "before", "NEW"), attrs("change"));
    }

    @Test
    public void valuesThatUseTheResultAreReadWhenTheMethodEnds() {
        start();
        traced("Attrs", "changeAtEnd", new Order("o1", "NEW"));
        assertEquals(map("at.end", "CHANGED r"), attrs("changeAtEnd"));
    }

    @Test
    public void overloadsAreToldApartAndPrivateOnesCovered() {
        start();
        traced("Attrs", "overloads");
        List<Object> found = new ArrayList<Object>();
        TraceRecord overloads = method(onlySpan("outer"), "overloads");
        for (int i = 0; i < overloads.numChildren(); i++) {
            found.add(attrs(overloads.getChild(i)));
        }
        assertEquals(Arrays.<Object>asList(map("text", "a"), map("number", 7)), found);
    }

    @Test
    public void instanceAndDefaultMethodsOfInterfaces() {
        start();
        traced("Attrs", "instance");
        assertEquals(map("who", "me", "p", "x"), attrs("hidden"));
        assertEquals(map("q", "y"), attrs("byDefault"));
    }

    @Test
    public void recursiveCallsHaveTheirOwnValues() {
        start();
        traced("Attrs", "recursive", 2);
        TraceRecord r = onlySpan("outer");
        for (int level = 2; level >= 0; level--) {
            r = method(r, "recursive");
            assertEquals(map("level", "" + level), attrs(r));
        }
    }

    @Test
    public void parametersMayHaveAnyName() {
        start();
        traced("Attrs", "clash", "a", "b", "c");
        assertEquals(map("tee", "a b"), attrs("clash"));
    }

    @Test
    public void parametersByName() {
        start();
        traced("Names", "byName", 3L, new Order("o1", "NEW"));
        assertEquals(map("named", "o1 3", "positions", "o1 3"), attrs("byName"));
        traced("Names", "reserved", "a", "b", "c");
        assertEquals(map("first", "a", "result", "returned"), attrs(method(spans("outer").get(1), "reserved")));
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void reservedNamesAreNeverParameters() {
        start();
        traced("ReservedNames", "reservedToo", "an argument", "another");
        assertEquals(map("error", "none/returned"), attrs("reservedToo"));
        assertEquals(1, warnings().size());
        assertTrue(warnings().get(0), warnings().get(0).contains("unknown name 'self' at 3 in \"${self}\" "
            + "(known: arg1, arg2, error, result, time)"));
    }

    @Test
    public void timeIsInMilliseconds() {
        start();
        traced("Attrs", "sleep", 20L);
        double took = Double.parseDouble((String) attrs("sleep").get("took"));
        assertTrue("ms: " + took, took >= 20 && took < 10000);
    }

    @Test
    public void textsAreCut() {
        start("annotations.text.max", "4");
        traced("Attrs", "raw", 123456, 2L, 0.5, true, "abcdef", 'c', new StringBuilder("ghijkl"));
        assertEquals(map("i", 123456, "l", 2L, "d", 0.5, "b", true, "s", "abcd", "c", "c", "o", "ghij"), attrs("raw"));
        traced("Attrs", "wide", 1L, 2.0, new Order("o1", "NEW"), 4, "five");
        assertEquals(map("third", "o1/N", "fifth", "five"), attrs(method(spans("outer").get(1), "wide")));
        traced("Attrs", "constant");
        assertEquals(map("constant", "alwa"), attrs(method(spans("outer").get(2), "constant")));
    }

    @Test
    public void textsAreCutAt1024CharactersByDefault() {
        start();
        String text = String.join("", Collections.nCopies(1025, "x"));
        traced("Attrs", "raw", 1, 2L, 0.5, true, text, 'c', null);
        assertEquals(text.substring(1), attrs("raw").get("s"));
        traced("Attrs", "raw", 1, 2L, 0.5, true, text.substring(1), 'c', null);
        assertEquals(text.substring(1), attrs(method(spans("outer").get(1), "raw")).get("s"));
    }

    @Test
    public void spanValuesGoToTheSurroundingSpanAndTheLastWins() {
        start();
        traced("Attrs", "toSpanTwice");
        assertEquals(map("last", "two"), attrs(onlySpan("outer")));
        assertEquals(map(), attrs("toSpan"));
    }

    @Test
    public void resultsReachTheSurroundingSpanOfAMethodWithoutTrace() {
        start();
        traced("Attrs", "resultToSpan", 6, 3);
        assertEquals(map("sum", 2, "sum.text", "2!"), attrs(onlySpan("outer")));
        assertEquals(map("sum.text", "2!"), attrs("resultToSpan"));
        try {
            traced("Attrs", "resultToSpan", 6, 0);
            fail("6 / 0");
        } catch (ArithmeticException e) {
            // the application's
        }
        assertEquals(map("sum.failure", "/ by zero"), attrs(spans("outer").get(1)));
    }

    @Test
    public void outsideATraceNothingIsRead() {
        start();
        final List<String> read = new ArrayList<String>();
        Object argument = new Object() {
            @Override
            public String toString() {
                read.add("read");
                return "x";
            }
        };
        call("Attrs", "raw", 1, 2L, 0.5, true, "s", 'c', argument);
        assertEquals(Collections.emptyList(), read);
        traced("Attrs", "raw", 1, 2L, 0.5, true, "s", 'c', argument);
        assertEquals("inside one it is, once", Collections.singletonList("read"), read);
        assertEquals(Collections.emptyList(), problems());
    }

    // ---- without parameter names

    /** Loads the classes as javac writes them with {@code -g:none}. */
    private void withoutNames() throws IOException {
        File dir = new File(f.home(), "nonames");
        for (String c : new String[] {"Attrs", "AttrsInterface", "Names"}) {
            String file = "com/example/annotatedapp/" + c + ".class";
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(file)) {
                ClassWriter cw = new ClassWriter(0);
                new ClassReader(is).accept(cw, ClassReader.SKIP_DEBUG);
                File out = new File(dir, file);
                assertTrue(out.getParentFile().isDirectory() || out.getParentFile().mkdirs());
                Files.write(out.toPath(), cw.toByteArray());
            }
        }
        app = new TransformingLoader(f.agent(), dir, PACKAGE);
    }

    @Test
    public void positionsWorkWithoutParameterNames() throws Exception {
        start();
        withoutNames();
        traced("Attrs", "wide", 1L, 2.0, new Order("o1", "NEW"), 4, "five");
        traced("Attrs", "raw", 1, 2L, 0.5, true, "text", 'c', null);
        traced("Attrs", "instance");
        traced("Attrs", "divide", 6, 2);
        assertEquals(map("third", "o1/NEW", "fifth", "five-4"), attrs(method(spans("outer").get(0), "wide")));
        assertEquals(map("i", 1, "l", 2L, "d", 0.5, "b", true, "s", "text", "c", "c"),
            attrs(method(spans("outer").get(1), "raw")));
        assertEquals(map("who", "me", "p", "x"), attrs(method(spans("outer").get(2), "hidden")));
        assertEquals("3 of 6", attrs(method(spans("outer").get(3), "divide")).get("result.text"));
        assertEquals(Collections.emptyList(), problems());
    }

    @Test
    public void namesOfParametersAreUnknownWhenTheClassFileHasNone() throws Exception {
        start();
        withoutNames();
        traced("Names", "byName", 3L, new Order("o1", "NEW"));
        assertEquals(map("positions", "o1 3"), attrs("byName"));
        assertEquals(Collections.singletonList("Annotation @Attr(\"named\") of com.example.annotatedapp.Names.byName(long, "
            + "com.example.annotatedtypes.Order) is skipped: unknown name 'order' at 3 in \"${order.id} ${count}\" "
            + "(known: arg1, arg2, error, time)"), warnings());
    }
}
