package com.jitlogic.zorka.instrument.annotations;

import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Counter;
import com.jitlogic.zorka.annotations.Failure;
import com.jitlogic.zorka.annotations.Gauge;
import com.jitlogic.zorka.annotations.Label;
import com.jitlogic.zorka.annotations.Timed;
import com.jitlogic.zorka.annotations.Trace;
import com.jitlogic.zorka.annotations.TracePoint;
import com.jitlogic.zorka.api.AnnotationData;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The Module's view of the annotations against the library itself. */
public class MembersUnitTest {

    private static final List<Class<?>> LIBRARY = Arrays.<Class<?>>asList(Trace.class, TracePoint.class, Attr.class,
        Timed.class, Counter.class, Gauge.class, Label.class, Failure.class);

    private static AnnotationData data(final Class<?> type, final Map<String, Object> values) {
        return new AnnotationData() {
            @Override
            public String type() {
                return type.getName();
            }

            @Override
            public Map<String, Object> values() {
                return values;
            }
        };
    }

    private static Object plain(Object value) {
        if (value instanceof Object[]) {
            List<Object> ret = new ArrayList<Object>();
            for (Object o : (Object[]) value) {
                ret.add(plain(o));
            }
            return ret;
        }
        return value instanceof Enum ? ((Enum<?>) value).name() : value;
    }

    @Test
    public void copyOfTheDefaultsIsTheLibrarys() {
        Map<String, Map<String, Object>> library = new TreeMap<String, Map<String, Object>>();
        for (Class<?> c : LIBRARY) {
            Map<String, Object> members = new TreeMap<String, Object>();
            for (Method m : c.getDeclaredMethods()) {
                if (m.getDefaultValue() != null) {
                    members.put(m.getName(), plain(m.getDefaultValue()));
                }
            }
            library.put(c.getSimpleName(), members);
        }
        Map<String, Map<String, Object>> copy = new TreeMap<String, Map<String, Object>>();
        for (Map.Entry<String, Map<String, Object>> e : Members.DEFAULTS.entrySet()) {
            copy.put(e.getKey(), new TreeMap<String, Object>(e.getValue()));
        }
        assertEquals(library, copy);
    }

    /** Every member of the library and the test that shows what it does. */
    private static final String[][] COVERED = {
        {"Trace", "value,type,minDurationMs,when", "TraceUnitTest"},
        {"TracePoint", "", "AnnotationsModuleUnitTest"},
        {"Attr", "value,expr,to,allow", "AttrUnitTest, MetricsUnitTest (METRICS, allow)"},
        {"Timed", "value,family,labels,on,when", "MetricsUnitTest"},
        {"Counter", "value,add,unit,family,labels,on,when", "MetricsUnitTest"},
        {"Gauge", "value,sample,unit,family,labels,on,when", "MetricsUnitTest"},
        {"Label", "value,expr,allow", "MetricsUnitTest"},
        {"Failure", "when,type,ignore", "FailureUnitTest, MetricsUnitTest"},
    };

    @Test
    public void newMemberMustBeAddedToThisList() {
        for (int i = 0; i < COVERED.length; i++) {
            Set<String> members = new TreeSet<String>();
            for (Method m : LIBRARY.get(i).getDeclaredMethods()) {
                members.add(m.getName());
            }
            Set<String> covered = new TreeSet<String>(Arrays.asList(COVERED[i][1].split(",")));
            covered.remove("");
            assertEquals(COVERED[i][0], LIBRARY.get(i).getSimpleName());
            assertEquals(COVERED[i][0] + ", add to " + COVERED[i][2], covered, members);
        }
    }

    /** The list above is the whole library: every top-level annotation in its class directory or jar. */
    @Test
    public void libraryHasNoOtherAnnotations() throws Exception {
        File root = new File(Trace.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Set<String> found = new TreeSet<String>();
        String dir = Trace.class.getPackage().getName().replace('.', '/') + "/";
        List<String> names = new ArrayList<String>();
        if (root.isDirectory()) {
            for (String f : new File(root, dir).list()) {
                names.add(dir + f);
            }
        } else {
            assertTrue(root.toString(), Files.exists(root.toPath()));
            try (java.util.jar.JarFile jar = new java.util.jar.JarFile(root)) {
                for (java.util.jar.JarEntry e : Collections.list(jar.entries())) {
                    names.add(e.getName());
                }
            }
        }
        for (String n : names) {
            if (n.startsWith(dir) && n.endsWith(".class") && n.indexOf('$') < 0) {
                Class<?> c = Class.forName(n.substring(0, n.length() - 6).replace('/', '.'));
                if (c.isAnnotation()) {
                    found.add(c.getSimpleName());
                }
            }
        }
        Set<String> expected = new TreeSet<String>();
        for (Class<?> c : LIBRARY) {
            expected.add(c.getSimpleName());
        }
        assertEquals(expected, found);
    }

    @Test
    public void membersComeFromTheClassFileElseFromTheDefaults() {
        Map<String, Object> values = new HashMap<String, Object>();
        values.put("value", "place-order");
        values.put("minDurationMs", 5L);
        Members m = Members.of(Collections.singletonList(data(Trace.class, values))).get(0);
        assertEquals("Trace", m.type());
        assertEquals("place-order", m.text("value"));
        assertEquals("app", m.text("type"));
        assertEquals(5L, m.number("minDurationMs"));
        assertEquals("@Trace(\"place-order\")", m.toString());
    }

    @Test
    public void containersAreUnfoldedInOrder() {
        AnnotationData a = data(Attr.class, Collections.<String, Object>singletonMap("value", "a"));
        AnnotationData b = data(Attr.class, Collections.<String, Object>singletonMap("value", "b"));
        AnnotationData list = data(Attr.List.class, Collections.<String, Object>singletonMap("value", Arrays.asList(a, b)));
        List<String> names = new ArrayList<String>();
        for (Members m : Members.of(Arrays.asList(list, data(TracePoint.class, Collections.<String, Object>emptyMap())))) {
            names.add(m.toString());
        }
        assertEquals(Arrays.asList("@Attr(\"a\")", "@Attr(\"b\")", "@TracePoint"), names);
    }

    @Test
    public void unknownAnnotationsOfThePackageAreLeftOut() {
        assertEquals(0, Members.of(Collections.singletonList(
            data(String.class, Collections.<String, Object>emptyMap()))).size());
    }

    @Test
    public void missingMemberWithoutDefaultIsNamed() {
        Members m = Members.of(Collections.singletonList(data(Timed.class, Collections.<String, Object>emptyMap()))).get(0);
        try {
            m.text("value");
            fail("no value");
        } catch (IllegalArgumentException e) {
            assertEquals("member 'value' is missing", e.getMessage());
        }
    }
}
