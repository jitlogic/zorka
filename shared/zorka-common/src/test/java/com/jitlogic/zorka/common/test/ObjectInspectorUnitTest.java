/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.test.support.*;
import com.jitlogic.zorka.common.util.AttrPath;
import com.jitlogic.zorka.common.util.JmxObject;
import com.jitlogic.zorka.common.util.ObjectInspector;
import com.jitlogic.zorka.common.util.RecordTemplate;
import com.jitlogic.zorka.common.util.ReflectionCache;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

import javax.management.ObjectName;
import javax.management.j2ee.statistics.TimeStatistic;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.util.*;

import static org.junit.Assert.*;

public class ObjectInspectorUnitTest extends CommonFixture {

    @Test
    public void testInspectStatic() {

        // Call specifically for methods or fields
        assertEquals((Integer)126, ObjectInspector.get(TestInspectorClass.class, "count()"));
        assertEquals((Integer)123, ObjectInspector.get(TestInspectorClass.class, ".count"));
        assertEquals((Integer)234, ObjectInspector.get(TestInspectorClass.class, ".priv"));

        // Automatic resolve
        assertEquals((Integer)125, ObjectInspector.get(TestInspectorClass.class, "count"));
    }


    @Test
    public void testInspectArray() {
        String[] array = {"c", "b", "a"};

        assertEquals("b", ObjectInspector.get(array, 1));
        assertEquals("c", ObjectInspector.get(array, 0));
    }


    @Test
    public void testInspectArrayLength() {
        String[] array = {"a", "b", "c"};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
    }


    @Test
    public void testInspectByteArrayLength() {
        byte[] array = {1, 2, 3};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
        assertEquals((Byte) (byte)2, ObjectInspector.get(array, 1));
    }


    @Test
    public void testInspectIntArrayLength() {
        int[] array = {1, 2, 3};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
        assertEquals((Integer)2, ObjectInspector.get(array, 1));
    }


    @Test
    public void testInspectLongArrayLength() {
        long[] array = {1, 2, 3};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
        assertEquals((Long)2L, ObjectInspector.get(array, 1));
    }

    @Test
    public void testInspectDoubleArrayLength() {
        double[] array = {1.0, 2.0, 3.0};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
        assertEquals(2.0, (Double) (ObjectInspector.get(array, 1)), 0.01);
    }

    @Test
    public void testInspectFloatArrayLength() {
        float[] array = {1, 2, 3};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
        assertEquals((float)2, (Float)(ObjectInspector.get(array, 1)), 0.01);
    }

    @Test
    public void testInspectShortArrayLength() {
        short[] array = {1, 2, 3};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
        assertEquals((Short) (short)2, ObjectInspector.get(array, 1));
    }


    @Test
    public void testInspectCharArrayLength() {
        char[] array = {'A', 'B', 'C'};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
        assertEquals((Character)(char)'B', ObjectInspector.get(array, 1));
    }


    @Test
    public void testInspectBooleanArrayElementsAndLength() {
        boolean[] array = {true, false, true};
        assertEquals((Integer)3, ObjectInspector.get(array, "length"));
        assertEquals(Boolean.TRUE, ObjectInspector.get(array, 0));
        assertEquals(Boolean.FALSE, ObjectInspector.get(array, 1));
        assertNull("index out of range", ObjectInspector.get(array, 3));
    }

    @Test
    public void testListArray() {
        String[] array = {"c", "b", "a"};

        assertEquals(Arrays.asList(0, 1, 2), ObjectInspector.list(array));
    }


    @Test
    public void testListIntArray() {
        int[] array = {1, 2, 3};

        assertEquals(Arrays.asList(0, 1, 2), ObjectInspector.list(array));
    }


    @Test
    public void testListBooleanArray() {
        boolean[] array = {true, false, true};

        assertEquals(Arrays.asList(0, 1, 2), ObjectInspector.list(array));
    }


    @Test
    public void testListEmptyIntArray() {
        assertEquals(Collections.emptyList(), ObjectInspector.list(new int[0]));
    }


    @Test
    public void testInspectMap() {
        Map<String, Integer> map = new HashMap<String, Integer>();
        map.put("a", 11);
        map.put("b", 22);
        map.put("c", 33);

        assertEquals((Integer)11, ObjectInspector.get(map, "a"));
        assertEquals((Integer)3, ObjectInspector.get(map, "size()"));
    }


    @Test
    public void testLisMap() {
        Map<String, Integer> map = new HashMap<String, Integer>();
        map.put("a", 11);
        map.put("b", 22);
        map.put("c", 33);

        assertEquals("sorted map keys", Arrays.asList("a", "b", "c"), ObjectInspector.list(map));
    }


    @Test
    public void testInspectList() {
        List<String> list = Arrays.asList("c", "b", "a");

        assertEquals("b", ObjectInspector.get(list, 1));
        assertEquals("c", ObjectInspector.get(list, 0));
    }

    @Test
    public void testInspectExceptionStackTrace() {
        Throwable e = new Exception().fillInStackTrace();

        Object o = ObjectInspector.get(e, "printStackTrace");

        assertTrue("should be a string", o instanceof String);
        assertTrue("should contain multiple lines", ((String) o).split("\n").length > 1);
    }

    @Test
    public void testListList() {
        List<String> list = Arrays.asList("c", "b", "a");

        assertEquals(Arrays.asList(0, 1, 2), ObjectInspector.list(list));
    }


    @Test
    public void testInspectJ2eeStats() throws Exception {
        TimeStatistic ts = (TimeStatistic) ObjectInspector.get(new TestStats(), "aaa");
        assertNotNull("didn't resolve anything", ts);
        assertEquals("stat name", "aaa", ts.getName());
    }


    @Test
    public void testListJ2eeStats() throws Exception {
        assertEquals(Arrays.asList("aaa", "bbb", "ccc"), ObjectInspector.list(new TestStats()));
    }


    @Test
    public void testInspectJmxObj() throws Exception {
        JmxObject jmxObject = mkJmxObject();

        assertEquals((Long)(long)100L, ObjectInspector.get(jmxObject, "Nom"));
    }


    @Test
    public void testListJmxObj() throws Exception {
        JmxObject jmxObject = mkJmxObject();

        assertEquals(Arrays.asList("Div", "Nom", "StrMap"), ObjectInspector.list(jmxObject));
    }


    private JmxObject mkJmxObject() throws Exception {
        TestJmx bean = new TestJmx();
        bean.setNom(100);
        bean.setDiv(200);
        ObjectName on = new ObjectName("zorka.test:name=test");
        testMbs.registerMBean(bean, on);
        return new JmxObject(on, testMbs, null);
    }


    @Test
    public void testRecordSubstitutions() {
        Map<String, Object> rec = ZorkaUtil.map("E0", "123", "E1", "4567", "R0", "aaa", "R1", "bbb");

        assertEquals("123!", ObjectInspector.substitute("${E0}!", rec));
        assertEquals("aaa", ObjectInspector.substitute("${R0}", rec));
        assertEquals("4", ObjectInspector.substitute("${E1.length()}", rec));
    }


    @Test
    public void testSubstituteSpecialChars() {
        Map<String, Object> rec = ZorkaUtil.map("A", "a $ b");
        assertEquals("a $ b", ObjectInspector.substitute("${A}", rec));
    }


    @Test
    public void testSubstitutedValuesAreTakenLiterally() {
        String[] values = { "a.Foo$Bar", "cost $1", "C:\\x", "x\\$b", "x\\" };

        for (String v : values) {
            Map<String, Object> rec = ZorkaUtil.map("A", v);
            assertEquals("record: " + v, v, ObjectInspector.substitute("${A}", rec));
            assertEquals("array: " + v, v, ObjectInspector.substitute("${0}", new Object[] { v }));
        }
    }


    @Test
    public void testInspectPrivateFieldInObjectWithSuperclass() throws Exception {
        // JDK 17+ failure, see 002-AGENT-STREAMING-FIXES/F-JDK17-TESTS (private ByteArrayInputStream.buf is not readable)
        Assume.assumeTrue("JDK 17+ failure", Double.parseDouble(System.getProperty("java.specification.version")) < 17);

        byte[] b1 = "ABCD".getBytes();
        ByteArrayInputStream bis = new ByteArrayInputStream(b1);

        byte[] b2 = ObjectInspector.get(bis, "buf");

        assertSame(b1, b2);
    }


    private static void assumeStrongEncapsulation() {
        // no --add-opens in zorka-common tests: private members of java.* are closed since JDK 16
        Assume.assumeTrue(Double.parseDouble(System.getProperty("java.specification.version")) >= 16);
    }


    @Test
    public void testInaccessibleJdkMemberYieldsNullAndOneWarning() {
        assumeStrongEncapsulation();
        List<String> warnings = new ArrayList<String>();
        ReflectionCache cache = new ReflectionCache(warnings::add);
        ByteArrayInputStream bis = new ByteArrayInputStream(new byte[]{1, 2});

        for (int i = 0; i < 3; i++) {
            assertNull(ObjectInspector.get(cache, bis, "buf"));
            assertNull(ObjectInspector.get(cache, bis, ".buf"));
        }

        // "buf" probes the getters first (silent misses), then the field; ".buf" shares the field entry
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("buf"));
    }


    @Test
    public void testStaticAccessorsOnInaccessibleJdkMemberDoNotThrow() {
        assumeStrongEncapsulation();
        ByteArrayInputStream bis = new ByteArrayInputStream(new byte[]{1, 2});

        assertNull(ObjectInspector.get(bis, "buf"));
        assertNull(ObjectInspector.getField(bis, "buf"));
        assertFalse(ObjectInspector.setField(bis, "buf", new byte[0]));
    }


    public static class AllThree {
        public String getValue() { return "get"; }
        public String isValue() { return "is"; }
        public String value() { return "plain"; }
        public static String getTotal() { return "static"; }
    }


    public static class IsAndPlain {
        public String isValue() { return "is"; }
        public String value() { return "plain"; }
    }


    @Test
    public void testGetterNamesAreTriedInOrder() {
        for (int i = 0; i < 2; i++) {
            assertEquals("get", ObjectInspector.getAttr(new AllThree(), "value"));
            assertEquals("is", ObjectInspector.getAttr(new IsAndPlain(), "value"));
            assertNull(ObjectInspector.getAttr(new IsAndPlain(), "noSuchAttribute"));
        }
    }


    @Test
    public void testClassReceiverGivesAttributesOfTheClassObjectAndItsStatics() {
        for (int i = 0; i < 2; i++) {
            assertEquals(AllThree.class.getName(), ObjectInspector.getAttr(AllThree.class, "name"));
            assertEquals("static", ObjectInspector.getAttr(AllThree.class, "total"));
        }
    }


    @Test
    public void testInaccessibleGetterGivesWayToAnotherNameWithOneWarning() throws Exception {
        assumeStrongEncapsulation();
        // a JDK enum of a package that is not exported: getName() cannot be called, name() of Enum can
        Object constant = Class.forName("sun.security.util.TlsChannelBinding$TlsChannelBindingType")
                .getEnumConstants()[0];
        List<String> warnings = new ArrayList<String>();
        ReflectionCache cache = new ReflectionCache(warnings::add);

        for (int i = 0; i < 3; i++) {
            assertEquals(constant.toString(), ObjectInspector.getAttr(cache, constant, "name"));
        }

        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("getName"));
    }


    @Test
    public void testJ2eeStatsAreReadOnEveryCall() {
        for (int i = 0; i < 2; i++) {
            TimeStatistic ts = (TimeStatistic) ObjectInspector.getAttr(new TestStats(), "bbb");
            assertEquals("bbb", ts.getName());
        }
    }


    public static class Typed {
        public byte b = 1;
        public int n = 5;
        public Map<String, String> m = new HashMap<String, String>();
        public String s;
    }


    private static Object nullText() {
        return new Object() {
            @Override
            public String toString() {
                return null;
            }
        };
    }


    @Test
    public void testSubstituteOfValueWhoseToStringReturnsNull() {
        Map<String, Object> rec = ZorkaUtil.<String, Object>map("A", nullText());
        Object[] vals = {nullText()};

        assertEquals("null", ObjectInspector.substitute("${A}", rec));
        assertEquals("null", ObjectInspector.substitute("${0}", vals));
        assertEquals("null", ObjectInspector.substitute("${A~10}", rec));
        assertEquals("null", ObjectInspector.substitute("${0~10}", vals));
        assertEquals("nu", ObjectInspector.substitute("${A~2}", rec));
        assertEquals("nu", ObjectInspector.substitute("${0~2}", vals));
        assertEquals("null", ObjectInspector.substitute("${A:def}", rec));
        assertEquals("null", ObjectInspector.substitute("${0:def}", vals));
    }


    @Test
    public void testSetFieldWithValueWhoseToStringReturnsNullStoresText() {
        Typed t = new Typed();

        assertTrue(ObjectInspector.setField(t, "s", nullText()));
        assertEquals("null", t.s);
    }


    @Test
    public void testSetFieldWithIncompatibleValueKeepsOldValue() {
        Typed t = new Typed();
        Map<String, String> m = t.m;

        assertFalse(ObjectInspector.setField(t, "b", "x"));
        assertFalse(ObjectInspector.setField(t, "n", null));
        assertFalse(ObjectInspector.setField(t, "n", "abc"));
        assertFalse(ObjectInspector.setField(t, "n", new Object()));
        assertFalse(ObjectInspector.setField(t, "m", "str"));

        assertEquals(1, t.b);
        assertEquals(5, t.n);
        assertSame(m, t.m);

        // compatible values still work
        assertTrue(ObjectInspector.setField(t, "n", "7"));
        assertEquals(7, t.n);
        assertTrue(ObjectInspector.setField(t, "m", null));
        assertNull(t.m);
    }


    @Test
    public void testSetFieldMismatchWarnsOnceThroughCache() {
        List<String> warnings = new ArrayList<String>();
        ReflectionCache cache = new ReflectionCache(warnings::add);
        Typed t = new Typed();

        for (int i = 0; i < 3; i++) {
            assertFalse(ObjectInspector.setField(cache, t, "b", "x"));
            assertFalse(ObjectInspector.setField(cache, t, "n", "abc"));
        }

        assertEquals(1, t.b);
        assertEquals(5, t.n);
        assertEquals(warnings.toString(), 2, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("field b"));
        assertTrue(warnings.get(1), warnings.get(1).contains("field n"));
    }


    public static class Narrow {
        public byte b;
        public Byte bb;
        public char c;
        public Character cc;
    }


    @Test
    public void testSetFieldOnByteAndCharFields() {
        List<String> warnings = new ArrayList<String>();
        ReflectionCache cache = new ReflectionCache(warnings::add);
        Narrow n = new Narrow();

        assertTrue(ObjectInspector.setField(cache, n, "b", Byte.valueOf((byte) 2)));
        assertTrue(ObjectInspector.setField(cache, n, "bb", Byte.valueOf((byte) 3)));
        assertTrue(ObjectInspector.setField(cache, n, "c", Character.valueOf('x')));
        assertTrue(ObjectInspector.setField(cache, n, "cc", Character.valueOf('y')));

        // JSON-like values: numbers arrive as Long, strings as String
        assertTrue(ObjectInspector.setField(cache, n, "b", 7L));
        assertTrue(ObjectInspector.setField(cache, n, "bb", 8L));
        assertTrue(ObjectInspector.setField(cache, n, "c", "z"));

        assertEquals(7, n.b);
        assertEquals(Byte.valueOf((byte) 8), n.bb);
        assertEquals('z', n.c);
        assertEquals(Character.valueOf('y'), n.cc);
        assertTrue(warnings.toString(), warnings.isEmpty());

        // a value that cannot be converted is rejected, the field keeps its value and one warning is logged
        assertFalse(ObjectInspector.setField(cache, n, "c", "xy"));
        assertFalse(ObjectInspector.setField(cache, n, "c", "xy"));
        assertEquals('z', n.c);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("field c"));
    }


    @Test
    public void testGetterOfNonPublicClassIsReadWithoutSetAccessible() throws Exception {
        Object hidden = ReflectionFixtures.hidden();

        assertEquals("hidden", ObjectInspector.get(hidden, "name"));
        assertEquals("hidden", ObjectInspector.get(hidden, "getName()"));

        Method m = ObjectInspector.lookupMethod(hidden.getClass(), "getName");
        assertEquals(Named.class, m.getDeclaringClass());
        assertFalse(m.isAccessible());
    }


    @Test
    public void testPrivateFieldOfNonPublicClassAndStaticOfClass() {
        Object hidden = ReflectionFixtures.hidden();

        assertEquals("s3cret", ObjectInspector.get(hidden, ".secret"));
        assertEquals("s3cret", ObjectInspector.getField(hidden, "secret"));
        assertTrue(ObjectInspector.setField(hidden, "secret", "other"));
        assertEquals("other", ObjectInspector.getField(hidden, "secret"));
        assertEquals((Integer) 7, ObjectInspector.get(ReflectionFixtures.hiddenClass(), "total"));
    }


    public static class PubFinal {
        public final String fin = "a";
        public static final String STAT = "s";
    }


    public interface WithStatic {
        static String getStat() {
            return "stat";
        }
    }


    public static class ImplementsWithStatic implements WithStatic {
    }


    @Test
    public void testSetPublicFinalInstanceFieldWritesAndStaticFinalFailsOnce() {
        PubFinal p = new PubFinal();

        assertEquals("a", ObjectInspector.getField(p, "fin"));
        assertTrue(ObjectInspector.setField(p, "fin", "b"));
        assertEquals("b", ObjectInspector.getField(p, "fin"));

        assertFalse(ObjectInspector.setField(PubFinal.class, "STAT", "x"));
        assertEquals("s", PubFinal.STAT);
    }


    @Test
    public void testGetterOfStaticMethodDeclaredByImplementedInterface() {
        assertEquals("stat", ObjectInspector.get(new ImplementsWithStatic(), "stat"));
    }


    @Test
    public void testMissesAreSilentAndCached() {
        List<String> warnings = new ArrayList<String>();
        ReflectionCache cache = new ReflectionCache(warnings::add);
        Object hidden = ReflectionFixtures.hidden();

        for (int i = 0; i < 3; i++) {
            assertNull(ObjectInspector.get(cache, hidden, "nothing"));
        }
        assertTrue(warnings.isEmpty());
        assertNull(ObjectInspector.lookupMethod(hidden.getClass(), "nothing"));
        assertNull(ObjectInspector.lookupMethod(hidden.getClass(), null));
        assertNull(ObjectInspector.lookupField(hidden.getClass(), "nothing"));
    }


    @Test
    public void testInspectPrivateFielfOfSuperclass() throws Exception {
        Properties props = props("AAA", "BBB");

        assertSame(props, ObjectInspector.get(new TestInspectorClass2(props), "props"));

    }


    private Properties props(String... kv) {
        Properties properties = new Properties();
        for (int i = 1; i < kv.length; i += 2) {
            properties.setProperty(kv[i - 1], kv[i]);
        }
        return properties;
    }


    @Test
    public void testSubstituteWithPropertyValues() {
        Properties props = props("zorka.home.dir", "/opt/zorka", "my.prop", "Oja!");
        ZorkaConfig conf = new ZorkaConfig(props);

        assertEquals("Oja! Zorka found in /opt/zorka !",
                ObjectInspector.substitute(ObjectInspector.reVarSubstPattern,
                    "${my.prop} Zorka found in ${zorka.home.dir} !", conf));

        assertEquals("This is ${non.existent}.",
                ObjectInspector.substitute(ObjectInspector.reVarSubstPattern,
                    "This is ${non.existent}.", conf));

        assertEquals("This is by default !",
                ObjectInspector.substitute(ObjectInspector.reVarSubstPattern,
                    "This is ${fubar:by default} !", conf));
    }

    @Test
    public void testGetClassName() {
        Assert.assertEquals("java.lang.String", ObjectInspector.get(String.class, "name"));
    }

    @Test
    public void testTrivialSubstitutions() {
        assertEquals("ab123cd", ObjectInspector.substitute("ab${0}cd", new Object[]{"123"}));
        assertEquals("3", ObjectInspector.substitute("${0.length()}", new Object[]{"123"}));
    }


    @Test
    public void testClassNameGet() {
        String str = "oja!";

        Object obj1 = ObjectInspector.get(str, "class");
        Object obj2 = ObjectInspector.get(obj1, "name");

        assertEquals("java.lang.String", obj2);
    }


    @Test
    public void testSubstituteWithDefaultVal1() {
        assertEquals("XXX", ObjectInspector.substitute("${X:XXX}", new HashMap<String, Object>()));
        assertEquals("ABC", ObjectInspector.substitute("${X:XXX}", ZorkaUtil.<String, Object>map("X", "ABC")));
        assertEquals("XXX", ObjectInspector.substitute("${0:XXX}", new Object[]{null}));
        assertEquals("ABC", ObjectInspector.substitute("${0:XXX}", new Object[]{"ABC"}));
    }


    @Test
    public void testSubstituteDefaultWithColons() {
        assertEquals("http://h:8080/x", ObjectInspector.substitute("${X:http://h:8080/x}", new HashMap<String, Object>()));
        assertEquals("http://h:8080/x", ObjectInspector.substitute("${0:http://h:8080/x}", new Object[]{null}));
        assertEquals("ABC", ObjectInspector.substitute("${X:http://h:8080/x}", ZorkaUtil.<String, Object>map("X", "ABC")));
        assertEquals("ABC", ObjectInspector.substitute("${0:http://h:8080/x}", new Object[]{"ABC"}));
    }


    @Test
    public void testSubstituteEmptyDefault() {
        assertEquals("ab", ObjectInspector.substitute("a${X:}b", new HashMap<String, Object>()));
        assertEquals("ab", ObjectInspector.substitute("a${0:}b", new Object[]{null}));
        assertEquals("ABC", ObjectInspector.substitute("${X:}", ZorkaUtil.<String, Object>map("X", "ABC")));
        assertEquals("ABC", ObjectInspector.substitute("${0:}", new Object[]{"ABC"}));
    }


    @Test
    public void testSubstituteColonDefaultWithLimit() {
        assertEquals("a:b", ObjectInspector.substitute("${X~3:a:b}", new HashMap<String, Object>()));
        assertEquals("a:b", ObjectInspector.substitute("${0~3:a:b}", new Object[]{null}));
    }


    @Test
    public void testSubstituteWithLimit() {
        assertEquals("ABC", ObjectInspector.substitute("${X~3}", ZorkaUtil.<String, Object>map("X", "ABCDEF")));
        assertEquals("ABC", ObjectInspector.substitute("${0~3}", new Object[]{"ABCDEF"}));
    }


    @Test
    public void testSubstituteWithDefaultAndLimit() {
        assertEquals("AB.YY", ObjectInspector.substitute("${X~2:XX}.${Y~2:YY}",
                ZorkaUtil.<String, Object>map("X", "ABCD")));
        assertEquals("AB.YY", ObjectInspector.substitute("${0~2:XX}.${1~2:YY}", new Object[]{"ABCD", null}));
    }


    @Test
    public void testSubstitutePropWithLimit() {
        Properties props = new Properties();
        props.setProperty("X", "ABCDEF");
        assertEquals("ABC", ObjectInspector.substitute(ObjectInspector.reVarSubstPattern,"${X~3}", new ZorkaConfig(props)));
    }

    @Test
    public void testSubstituteWithAlternatives() {
        assertEquals("ABC", ObjectInspector.substitute("${X|Y|Z}",
                ZorkaUtil.<String, Object>map("X", "ABC")));

        assertEquals("DEF", ObjectInspector.substitute("${X|Y|Z}",
                ZorkaUtil.<String, Object>map("Y", "DEF", "Z", "GHI")));

        assertEquals("GHI", ObjectInspector.substitute("${X|Y|Z}",
                ZorkaUtil.<String, Object>map("Z", "GHI")));

        assertEquals("JKL", ObjectInspector.substitute("${X|Y.A|Z}",
                ZorkaUtil.<String, Object>map("Y", ZorkaUtil.map("A", "JKL"))));

        assertEquals("ABC", ObjectInspector.substitute("${0|1}", new Object[]{null, "ABC"}));
    }

    @Test
    public void testSubstituteWithAlternativeProps() {

        Properties props = new Properties();
        props.setProperty("Y", "ABC");

        assertEquals("ABC", ObjectInspector.substitute(ObjectInspector.reVarSubstPattern,"${X|Y|Z}", new ZorkaConfig(props)));
    }


    @Test
    public void testGetAttrEmptyKeyIsUnknownAttribute() {
        Map<String, Object> map = new HashMap<String, Object>();
        map.put("a", 11);

        Object[] receivers = {map, new TestInspectorClass(), new Object(), TestInspectorClass.class};

        for (Object receiver : receivers) {
            Object unknown = ObjectInspector.getAttr(receiver, "noSuchAttribute");
            assertEquals("receiver: " + receiver, unknown, ObjectInspector.getAttr(receiver, ""));
        }
    }

    @Test
    public void testGetAttrOfContainerThatCannotAnswerIsMissing() {
        Map<String, Object> throwing = new HashMap<String, Object>() {
            @Override
            public Object get(Object key) {
                throw new IllegalStateException("hostile map");
            }
        };
        assertNull(ObjectInspector.getAttr(throwing, "a"));
        assertNull(ObjectInspector.getAttr(Arrays.asList("x"), "name"));      // not an index
        assertNull(ObjectInspector.getAttr(Arrays.asList("x"), 5));           // out of range
        assertNull(ObjectInspector.getAttr(new Object[0], "requestURI"));     // not an index
        assertNull(ObjectInspector.getAttr(new int[1], 3));                   // out of range
        assertEquals("x", ObjectInspector.getAttr(Arrays.asList("x"), "0"));
    }

    @Test
    public void testGetAttrOfMapAndThrowableWithHostileKeyOrBodyIsMissing() {
        Object hostileKey = new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("hostile key");
            }
        };
        Map<Object, Object> throwing = new HashMap<Object, Object>() {
            @Override
            public Object get(Object key) {
                throw new IllegalStateException("hostile map");
            }
        };
        assertNull(ObjectInspector.getAttr(throwing, hostileKey));
        Throwable unprintable = new Exception() {
            @Override
            public void printStackTrace(java.io.PrintWriter s) {
                throw new IllegalStateException("hostile throwable");
            }
        };
        assertNull(ObjectInspector.getAttr(unprintable, ObjectInspector.STACK_TRACE_KEY));
    }

    @Test
    public void testGetAttrOfCompositeDataWithMistypedKeyStillThrows() throws Exception {
        javax.management.openmbean.CompositeData data = new javax.management.openmbean.CompositeDataSupport(
                new javax.management.openmbean.CompositeType("t", "t", new String[]{"a"}, new String[]{"a"},
                        new javax.management.openmbean.OpenType<?>[]{javax.management.openmbean.SimpleType.STRING}),
                new String[]{"a"}, new Object[]{"v"});
        assertEquals("v", ObjectInspector.getAttr(data, "a"));
        try {
            ObjectInspector.getAttr(data, "noSuchKey");
            fail("a key the CompositeData does not have must reach the caller as an exception");
        } catch (javax.management.openmbean.InvalidKeyException e) {
            // expected: behaves as before
        }
    }

    /** A row with one column "a" holding the value. */
    private static javax.management.openmbean.CompositeData tabularRow(String value)
            throws javax.management.openmbean.OpenDataException {
        javax.management.openmbean.CompositeType type = new javax.management.openmbean.CompositeType("t", "t",
                new String[]{"a"}, new String[]{"a"},
                new javax.management.openmbean.OpenType<?>[]{javax.management.openmbean.SimpleType.STRING});
        return new javax.management.openmbean.CompositeDataSupport(type, new String[]{"a"}, new Object[]{value});
    }

    /**
     * A TabularData with one index value "a" and the given row for it, which is not a Map (the JDK's
     * TabularDataSupport is one). Any other key gives no row; a key with the wrong number of parts throws
     * InvalidKeyException, as the JDK table does.
     */
    private static javax.management.openmbean.TabularData oneRowTable(final javax.management.openmbean.CompositeData row) {
        java.lang.reflect.InvocationHandler handler = new java.lang.reflect.InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                switch (method.getName()) {
                    case "get":
                        Object[] keys = (Object[]) args[0];
                        if (keys.length != 1) {
                            throw new javax.management.openmbean.InvalidKeyException("wrong number of parts: " + keys.length);
                        }
                        return "a".equals(keys[0]) ? row : null;
                    case "equals":
                        return proxy == args[0];
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "toString":
                        return "one-row table";
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            }
        };
        return (javax.management.openmbean.TabularData) java.lang.reflect.Proxy.newProxyInstance(
                ObjectInspectorUnitTest.class.getClassLoader(),
                new Class<?>[]{javax.management.openmbean.TabularData.class}, handler);
    }

    @Test
    public void testGetAttrOfTabularDataWithoutRowIsNull() throws Exception {
        javax.management.openmbean.TabularData table = oneRowTable(tabularRow("v"));
        assertNull(ObjectInspector.getAttr(table, "b"));
        assertNull(ObjectInspector.get(table, "b"));
        assertNull(AttrPath.of("b").read(table));
    }

    @Test
    public void testGetAttrOfTabularDataWithRowGivesRow() throws Exception {
        javax.management.openmbean.CompositeData row = tabularRow("v");
        javax.management.openmbean.TabularData table = oneRowTable(row);
        assertEquals(row, ObjectInspector.getAttr(table, "a"));
        assertEquals("v", ObjectInspector.get(table, "a", "a"));
        assertEquals(row, AttrPath.of("a").read(table));
    }

    @Test
    public void testGetAttrOfTabularDataWithMistypedKeyStillThrows() throws Exception {
        javax.management.openmbean.TabularData table = oneRowTable(tabularRow("v"));
        try {
            ObjectInspector.getAttr(table, "a,b");
            fail("a key with the wrong number of parts must reach the caller as an exception");
        } catch (javax.management.openmbean.InvalidKeyException e) {
            // expected: a wrong key is not a missing row
        }
    }

    /** A row with a column "a" and a column "nested" that is itself a CompositeData with a column "a". */
    private static javax.management.openmbean.CompositeData nestedRow()
            throws javax.management.openmbean.OpenDataException {
        javax.management.openmbean.CompositeData nested = tabularRow("n");
        javax.management.openmbean.CompositeType type = new javax.management.openmbean.CompositeType("r", "r",
                new String[]{"a", "nested"}, new String[]{"a", "nested"},
                new javax.management.openmbean.OpenType<?>[]{javax.management.openmbean.SimpleType.STRING,
                        nested.getCompositeType()});
        return new javax.management.openmbean.CompositeDataSupport(type, new String[]{"a", "nested"},
                new Object[]{"v", nested});
    }

    /** Paths below a table that lead nowhere: unknown column, unknown column deeper down, key of the wrong shape. */
    private static final String[][] LOST_IN_TABLE = {{"a", "nosuch"}, {"a", "nested", "nosuch"}, {"a", ""},
            {"a,b"}, {"a,b", "a"}};

    @Test
    public void testPathPassingTabularDataGivesNullWhereItLeadsNowhere() throws Exception {
        javax.management.openmbean.TabularData table = oneRowTable(nestedRow());
        assertEquals("n", ObjectInspector.get(table, "a", "nested", "a"));
        for (String[] path : LOST_IN_TABLE) {
            assertNull(Arrays.toString(path), ObjectInspector.get(table, (Object[]) path));
            assertNull(Arrays.toString(path), AttrPath.of((Object[]) path).read(table));
        }
        // the table need not be the first object of the path
        assertNull(ObjectInspector.get(ZorkaUtil.map("t", table), "t", "a", "nosuch"));
        assertNull(AttrPath.of("t", "a", "nosuch").read(ZorkaUtil.map("t", table)));
    }

    @Test
    public void testTemplatesUseDefaultWhereAPathBelowTabularDataLeadsNowhere() throws Exception {
        Map<String, Object> record = ZorkaUtil.map("X", oneRowTable(nestedRow()));
        Object[] values = {oneRowTable(nestedRow())};
        for (String attrs : new String[]{"a.nosuch", "a.nested.nosuch", "a,b", "a,b.a"}) {
            assertEquals(attrs, "def", ObjectInspector.substitute("${X." + attrs + ":def}", record));
            assertEquals(attrs, "def", ObjectInspector.substitute("${0." + attrs + ":def}", values));
            assertEquals(attrs, "def", RecordTemplate.of("${X." + attrs + ":def}").render(record));
        }
    }

    @Test
    public void testPathPassingNoTabularDataStillThrows() throws Exception {
        javax.management.openmbean.CompositeData row = nestedRow();
        for (String[] path : new String[][]{{"nosuch"}, {"nested", "nosuch"}, {""}}) {
            try {
                ObjectInspector.get(row, (Object[]) path);
                fail("expected an exception for " + Arrays.toString(path));
            } catch (IllegalArgumentException e) {
                // expected: behaves as before
            }
            try {
                AttrPath.of((Object[]) path).read(row);
                fail("expected an exception from AttrPath for " + Arrays.toString(path));
            } catch (IllegalArgumentException e) {
                // expected: as ObjectInspector.get
            }
        }
    }

    /**
     * A JDK table with the index columns k0, k1, ... of the given types and one more column "v", one row per given set
     * of values.
     */
    private static javax.management.openmbean.TabularDataSupport jdkTable(
            javax.management.openmbean.OpenType<?>[] indexTypes, Object[]... rows)
            throws javax.management.openmbean.OpenDataException {
        String[] index = new String[indexTypes.length];
        String[] names = new String[indexTypes.length + 1];
        javax.management.openmbean.OpenType<?>[] types =
                Arrays.copyOf(indexTypes, names.length, javax.management.openmbean.OpenType[].class);
        for (int i = 0; i < index.length; i++) {
            index[i] = names[i] = "k" + i;
        }
        names[index.length] = "v";
        types[index.length] = javax.management.openmbean.SimpleType.STRING;
        javax.management.openmbean.CompositeType rowType =
                new javax.management.openmbean.CompositeType("row", "row", names, names, types);
        javax.management.openmbean.TabularDataSupport table = new javax.management.openmbean.TabularDataSupport(
                new javax.management.openmbean.TabularType("table", "table", rowType, index));
        for (Object[] row : rows) {
            table.put(new javax.management.openmbean.CompositeDataSupport(rowType, names, row));
        }
        return table;
    }

    private static void assertWrongKey(Object table, Object key) {
        try {
            ObjectInspector.getAttr(table, key);
            fail("expected InvalidKeyException for " + key);
        } catch (javax.management.openmbean.InvalidKeyException e) {
            // expected: a wrong key is not a missing row
        }
        assertNull(AttrPath.of(key).read(table));
        assertNull(ObjectInspector.get(table, key));
    }

    private static void assertRow(String expected, Object table, Object key) {
        Object row = ObjectInspector.getAttr(table, key);
        assertTrue("no row for " + key, row instanceof javax.management.openmbean.CompositeData);
        assertEquals(expected, ((javax.management.openmbean.CompositeData) row).get("v"));
        assertEquals(expected, ObjectInspector.get(table, key, "v"));
        assertEquals(expected, AttrPath.of(key, "v").read(table));
    }

    private static void assertNoRow(Object table, Object key) {
        assertNull(ObjectInspector.getAttr(table, key));
        assertNull(ObjectInspector.get(table, key, "v"));
        assertNull(AttrPath.of(key, "v").read(table));
    }

    @Test
    public void testJdkTableWithStringIndexGivesRows() throws Exception {
        Object table = jdkTable(new javax.management.openmbean.OpenType<?>[]{
                javax.management.openmbean.SimpleType.STRING}, new Object[]{"a", "va"});
        assertRow("va", table, "a");
        assertRow("va", table, new Object[]{"a"});
        assertNoRow(table, "nosuch");
        assertNoRow(table, null);
        assertNoRow(table, new Object[0]);
        assertWrongKey(table, "a,b");
        assertWrongKey(table, "a,");
        assertWrongKey(table, ",");
    }

    @Test
    public void testJdkTableWithIntegerIndexTakesOnlyKeysOfThatType() throws Exception {
        Object table = jdkTable(new javax.management.openmbean.OpenType<?>[]{
                javax.management.openmbean.SimpleType.INTEGER}, new Object[]{7, "seven"});
        assertRow("seven", table, new Object[]{7});
        assertWrongKey(table, "7");
        assertWrongKey(table, 7);
    }

    @Test
    public void testJdkTableWithTwoPartIndexSplitsKeyAtCommas() throws Exception {
        Object table = jdkTable(new javax.management.openmbean.OpenType<?>[]{
                        javax.management.openmbean.SimpleType.STRING, javax.management.openmbean.SimpleType.STRING},
                new Object[]{"x", "y", "xy"}, new Object[]{"x", "", "x-empty"});
        assertRow("xy", table, "x,y");
        assertRow("x-empty", table, "x,");
        assertNoRow(table, "x,z");
        assertWrongKey(table, "x");
        assertWrongKey(table, "x,y,z");
    }

    @Test
    public void testMapThatIsNoTableAnswersAsBefore() {
        Map<Object, Object> map = new HashMap<Object, Object>();
        map.put("a,b", "joined");
        map.put(7, "seven");
        assertEquals("joined", ObjectInspector.getAttr(map, "a,b"));
        assertEquals("seven", ObjectInspector.getAttr(map, 7));
        assertNull(ObjectInspector.getAttr(map, "7"));
        assertNull(ObjectInspector.getAttr(map, "nosuch"));
    }


    public static class DotParent {
        private String inherited = "from the parent";
    }


    public static class DotChild extends DotParent {
        private static String shared = "static";
        private String own = "own";
    }


    @Test
    public void testDotKeyAnswersAsBefore() {
        List<String> warnings = new ArrayList<String>();
        ReflectionCache cache = new ReflectionCache(warnings::add);
        DotChild obj = new DotChild();

        for (int i = 0; i < 2; i++) {   // the first read and a hit
            assertEquals("own", ObjectInspector.getAttr(cache, obj, ".own"));
            assertEquals("own", ObjectInspector.getAttr(cache, obj, "..own"));
            assertEquals("from the parent", ObjectInspector.getAttr(cache, obj, ".inherited"));
            assertEquals("static", ObjectInspector.getAttr(cache, obj, ".shared"));
            assertEquals("static", ObjectInspector.getAttr(cache, DotChild.class, ".shared"));
            assertNull(ObjectInspector.getAttr(cache, obj, ".absent"));
            assertNull(ObjectInspector.getAttr(cache, DotChild.class, ".absent"));
            assertNull(ObjectInspector.getAttr(cache, obj, "."));
        }

        obj.own = "changed";
        assertEquals("changed", ObjectInspector.getAttr(cache, obj, ".own"));
        assertEquals(warnings.toString(), 0, warnings.size());
    }


    @Test
    public void testDotKeyIsNotMistakenForAFieldName() {
        ReflectionCache cache = new ReflectionCache(msg -> fail(msg));

        // no field is named ".own": this caches a miss under that very string
        assertNull(cache.field(DotChild.class, ".own").field());

        assertEquals("own", ObjectInspector.getAttr(cache, new DotChild(), ".own"));
    }


    @Test
    public void testDotKeyIsLookedUpOncePerClass() {
        final List<String> lookups = new ArrayList<String>();
        ReflectionCache cache = new ReflectionCache(msg -> fail(msg)) {
            @Override
            public Entry field(Class<?> clazz, String name) {
                lookups.add(name);
                return super.field(clazz, name);
            }
        };
        DotChild obj = new DotChild();

        assertEquals("own", ObjectInspector.getAttr(cache, obj, ".own"));
        assertEquals(Collections.singletonList("own"), lookups);

        lookups.clear();
        for (int i = 0; i < 1000; i++) {
            assertEquals("own", ObjectInspector.getAttr(cache, obj, ".own"));
        }
        assertEquals(Collections.<String>emptyList(), lookups);
    }


    @Test
    public void testDotKeyHitsAllocateNothing() {
        java.lang.management.ThreadMXBean bean = java.lang.management.ManagementFactory.getThreadMXBean();
        Assume.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) bean;
        Assume.assumeTrue(threads.isThreadAllocatedMemorySupported() && threads.isThreadAllocatedMemoryEnabled());
        long id = Thread.currentThread().getId();

        ReflectionCache cache = new ReflectionCache(msg -> fail(msg));
        DotChild obj = new DotChild();
        // own, inherited, absent, and a static field of a Class receiver
        Object[] receivers = { obj, obj, obj, DotChild.class };
        String[] keys = { ".own", ".inherited", ".absent", ".shared" };

        final int hits = 10000;
        Object sink = null;
        for (int i = 0; i < 2 * hits; i++) sink = ObjectInspector.getAttr(cache, receivers[i % 4], keys[i % 4]);
        for (int kind = 0; kind < keys.length; kind++) {
            long before = threads.getThreadAllocatedBytes(id);
            for (int i = 0; i < hits; i++) sink = ObjectInspector.getAttr(cache, receivers[kind], keys[kind]);
            long allocated = threads.getThreadAllocatedBytes(id) - before;
            assertTrue(keys[kind] + ": " + allocated + " bytes for " + hits + " hits", allocated < 8L * hits);
        }
        assertEquals("static", sink);
    }

}
