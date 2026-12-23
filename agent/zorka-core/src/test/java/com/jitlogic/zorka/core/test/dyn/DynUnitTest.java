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

package com.jitlogic.zorka.core.test.dyn;

import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.core.test.dyn.DynFixtures.ByParam;
import com.jitlogic.zorka.core.test.dyn.DynFixtures.ByReturn;
import com.jitlogic.zorka.core.test.dyn.DynFixtures.Named;
import com.jitlogic.zorka.core.test.dyn.DynFixtures.Person;
import com.jitlogic.zorka.core.test.dyn.DynFixtures.Pet;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures.Failing;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures.Hostile;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures.HostileThrower;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Behaviour of the reflective Dyn: every failing case is repeated three times and must warn exactly once.
 */
public class DynUnitTest {

    private final List<String> warnings = new ArrayList<String>();

    private final DynImpl dyn = new DynImpl(warnings::add, false);

    private void assertWarnings(int expected) {
        assertEquals(warnings.toString(), expected, warnings.size());
    }

    // ---- call -----------------------------------------------------------------------------------------------

    @Test
    public void testCallPublicMethodOfNonPublicClassThroughPublicInterface() {
        for (int i = 0; i < 3; i++) {
            assertEquals("impl", dyn.call(new Impl(), "getName"));
        }
        assertWarnings(0);
    }

    @Test
    public void testCallMethodOfNonPublicJdkClass() {
        List<String> unmodifiable = Collections.unmodifiableList(Arrays.asList("a", "b"));

        assertEquals(2, dyn.call(unmodifiable, "size"));
        assertEquals("b", dyn.call(unmodifiable, "get", 1));
        assertWarnings(0);
    }

    @Test
    public void testCallPrivateAndPackagePrivateMethods() {
        Impl impl = new Impl();

        for (int i = 0; i < 3; i++) {
            assertEquals("hidden-impl", dyn.call(impl, "secret"));
            assertEquals("pp-x", dyn.call(impl, "packagePrivate", "x"));
        }
        assertWarnings(0);
    }

    @Test
    public void testOverloadsOfEqualArityAreChosenByArgumentTypes() {
        Impl impl = new Impl();

        for (int i = 0; i < 3; i++) {
            assertEquals("S", dyn.call(impl, "pick", "a"));
            assertEquals("I", dyn.call(impl, "pick", 1));
            assertEquals("O", dyn.call(impl, "pick", 2.5));
        }
        assertWarnings(0);
    }

    @Test
    public void testPrimitivesAndWrappers() {
        Impl impl = new Impl();

        assertEquals(5, dyn.call(impl, "add", 2, 3));
        assertEquals(8, dyn.call(impl, "inc", 7));
        assertEquals(false, dyn.call(impl, "flag", true));
        assertEquals("null", dyn.call(impl, "nullable", (Object) null));
        assertEquals("L5", dyn.call(impl, "scale", 5L));
        assertWarnings(0);
    }

    @Test
    public void testNoWideningArgumentMismatchIsNotFound() {
        Impl impl = new Impl();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.call(impl, "scale", 5));       // int does not widen to long
            assertNull(dyn.call(impl, "add", 1, null));   // null does not fit a primitive
        }
        assertWarnings(2);
    }

    @Test
    public void testMissingMethodAndStaticMethodWarnOnce() {
        Impl impl = new Impl();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.call(impl, "nothing"));
        }
        assertWarnings(1);

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.call(impl, "stat"));
        }
        assertWarnings(2);
    }

    @Test
    public void testTargetExceptionReturnsNullWithOneWarning() {
        Impl impl = new Impl();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.call(impl, "boom"));
        }
        assertWarnings(1);
        assertTrue(warnings.get(0), warnings.get(0).contains("boom"));
        assertEquals("the method keeps working", "same", dyn.call(impl, "same"));
    }

    @Test
    public void testTargetExceptionThatCannotBePrintedReturnsNullWithOneWarning() {
        for (int i = 0; i < 3; i++) {
            assertNull(dyn.call(new HostileThrower(), "boom"));
        }
        assertWarnings(1);
        assertTrue(warnings.get(0), warnings.get(0).contains(Hostile.class.getName()));
    }

    @Test
    public void testProxyReturnsDefaultWhenTheTargetExceptionCannotBePrinted() {
        Failing f = dyn.as(Failing.class, new HostileThrower());

        for (int i = 0; i < 3; i++) {
            assertNull(f.boom());
            assertEquals(0, f.count());
        }
        assertWarnings(2);
        for (String warning : warnings) {
            assertTrue(warning, warning.contains(Hostile.class.getName()));
        }
    }

    @Test
    public void testCallOrThrowPassesTheTargetExceptionOnWithoutWarning() {
        Impl impl = new Impl();

        for (int i = 0; i < 3; i++) {
            try {
                dyn.callOrThrow(impl, "boom");
                fail("expected the target's exception");
            } catch (IllegalStateException e) {
                assertEquals("boom", e.getMessage());
            }
            try {
                dyn.callOrThrow(impl, "fatal");
                fail("expected the target's error");
            } catch (AssertionError e) {
                assertEquals("fatal", e.getMessage());
            }
            try {
                dyn.callOrThrow(impl, "checked");
                fail("expected the target's checked exception, wrapped");
            } catch (UndeclaredThrowableException e) {
                assertEquals("checked", e.getCause().getMessage());
            }
        }
        assertWarnings(0);
        assertEquals("the call itself is call's", "pp-x", dyn.callOrThrow(impl, "packagePrivate", "x"));
    }

    @Test
    public void testCallOrThrowOfAMissingMethodIsNullWithOneWarningLikeCall() {
        Impl impl = new Impl();

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.callOrThrow(impl, "nothing"));
        }
        assertNull(dyn.callOrThrow(null, "x"));
        assertWarnings(1);
    }

    @Test
    public void testCallStillSwallowsWhatCallOrThrowPassesOn() {
        assertNull(dyn.call(new Impl(), "checked"));
        assertNull(dyn.call(new Impl(), "fatal"));
    }

    @Test
    public void testInaccessibleJdkMethodReturnsNullWithOneWarning() {
        // surefire opens java.lang and java.util only: java.io.File.isInvalid() is package-private and closed
        File f = new File("x");

        for (int i = 0; i < 3; i++) {
            assertNull(dyn.call(f, "isInvalid"));
        }
        assertWarnings(1);
    }

    @Test
    public void testNullReceiverNameAndArgsNeverThrow() {
        assertNull(dyn.call(null, "x"));
        assertNull(dyn.call(new Impl(), null));
        assertEquals("same", dyn.call(new Impl(), "same", (Object[]) null));
        assertWarnings(0);
    }

    /** Declares {@code value()} with a wider return type: the implementation gets a bridge method. */
    public interface Valued {
        Object value();
    }

    /** A bridge, an overload of arity 1 and a hiding superclass method for calls without arguments. */
    public static class NoArgs implements Valued {
        @Override
        public String value() {
            return "none";
        }

        public String value(String s) {
            return "one-" + s;
        }

        public String only(String s) {
            return "only-" + s;
        }
    }

    public static class NoArgsChild extends NoArgs {
        @Override
        public String value() {
            return "child";
        }
    }

    @Test
    public void testCallWithoutArgumentsTakesTheMethodOfThatArity() {
        for (int i = 0; i < 3; i++) {
            assertEquals("none", dyn.call(new NoArgs(), "value"));
            assertEquals("child", dyn.call(new NoArgsChild(), "value"));
            assertEquals("child", dyn.callOrThrow(new NoArgsChild(), "value"));
            assertEquals("one-x", dyn.call(new NoArgs(), "value", "x"));
        }
        assertWarnings(0);
        for (int i = 0; i < 3; i++) {
            assertNull("only an overload with an argument", dyn.call(new NoArgs(), "only"));
        }
        assertWarnings(1);
    }

    // ---- field ----------------------------------------------------------------------------------------------

    @Test
    public void testFieldOfPrivateSuperclassField() {
        SubOfSecret o = new SubOfSecret();

        for (int i = 0; i < 3; i++) {
            assertEquals("top", dyn.field(o, "secret"));
            assertEquals("own", dyn.field(o, "own"));
            assertEquals(5, dyn.field(o, "visible"));
        }
        assertWarnings(0);
    }

    @Test
    public void testMissingAndInaccessibleFieldsWarnOnce() {
        for (int i = 0; i < 3; i++) {
            assertNull(dyn.field(new SubOfSecret(), "nothing"));
            assertNull(dyn.field(new ByteArrayInputStream(new byte[]{1}), "buf"));
            assertNull(dyn.field(null, "x"));
        }
        assertWarnings(2);
    }

    // ---- get ------------------------------------------------------------------------------------------------

    @Test
    public void testGetFollowsPathsLikeUtilGet() {
        Map<String, Object> inner = new HashMap<String, Object>();
        inner.put("k", new Bean());
        Map<String, Object> outer = new HashMap<String, Object>();
        outer.put("inner", inner);

        assertEquals("T", dyn.get(outer, "inner", "k", "title"));
        assertEquals(true, dyn.get(outer, "inner", "k", "ok"));
        assertEquals("y", dyn.get(outer, "inner", "k", "items", "1"));
        assertEquals((Integer) 3, dyn.get("abc", "length()"));
        assertEquals("T", dyn.get(new Bean(), ".title"));
        assertSame(inner, dyn.get(outer, "inner"));
        assertSame(outer, dyn.get(outer));
        assertEquals("impl", dyn.get(new Impl(), "name"));
        assertWarnings(0);
    }

    @Test
    public void testGetMissesAndFailuresAreSilent() {
        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(new Bean(), "nothing"));
            assertNull(dyn.get(new Bean(), "items", "9"));
            assertNull(dyn.get(null, "x"));
            assertNull(dyn.get(new HashMap<String, Object>(), "a", "b"));
        }
        assertWarnings(0);
    }

    @Test
    public void testGetOfInaccessibleMemberWarnsOnce() {
        for (int i = 0; i < 3; i++) {
            assertNull(dyn.get(new ByteArrayInputStream(new byte[]{1}), "buf"));
        }
        assertWarnings(1);
    }

    // ---- each -----------------------------------------------------------------------------------------------

    private static List<Object> list(Iterable<Object> it) {
        List<Object> out = new ArrayList<Object>();
        for (Object o : it) {
            out.add(o);
        }
        return out;
    }

    @Test
    public void testEachOverCollectionLikes() {
        List<String> src = Arrays.asList("a", "b");
        Iterator<String> iter = src.iterator();

        assertEquals(Arrays.<Object>asList("a", "b"), list(dyn.each(src)));
        assertEquals(Arrays.<Object>asList("a", "b"), list(dyn.each(iter)));
        assertEquals(Arrays.<Object>asList("a", "b"), list(dyn.each(Collections.enumeration(src))));
        assertEquals(Arrays.<Object>asList("a", "b"), list(dyn.each(new String[]{"a", "b"})));
        assertEquals(Arrays.<Object>asList(1, 2, 3), list(dyn.each(new int[]{1, 2, 3})));
        assertEquals(Arrays.<Object>asList((byte) 1), list(dyn.each(new byte[]{1})));
    }

    @Test
    public void testEachOverMapIsItsEntrySet() {
        Map<String, Integer> m = new LinkedHashMap<String, Integer>();
        m.put("a", 1);
        m.put("b", 2);

        List<Object> entries = list(dyn.each(m));

        assertEquals(2, entries.size());
        Map.Entry<?, ?> first = (Map.Entry<?, ?>) entries.get(0);
        assertEquals("a", first.getKey());
        assertEquals(1, first.getValue());
    }

    @Test
    public void testEachOverNullAndPlainObject() {
        Object plain = DynFixtures.plainObject();

        assertFalse(dyn.each(null).iterator().hasNext());
        assertEquals(Collections.singletonList(plain), list(dyn.each(plain)));
        assertEquals(Collections.singletonList("s"), list(dyn.each("s")));
        assertWarnings(0);
    }

    // ---- as -------------------------------------------------------------------------------------------------

    @Test
    public void testAsNullAndInstanceAreReturnedAsIs() {
        Impl impl = new Impl();

        assertNull(dyn.as(Named.class, null));
        assertSame(impl, dyn.as(Named.class, impl));
        assertSame(impl, dyn.as(Object.class, impl));
        assertWarnings(0);
    }

    @Test
    public void testAsRejectsBadInterfaces() {
        Owner owner = new Owner("o");

        assertIllegal(DynFixtures.hiddenInterface(), owner);   // not public
        assertIllegal(ArrayList.class, owner);                  // not an interface
        assertIllegal(ByParam.class, owner);                    // application type as a parameter
        assertIllegal(ByReturn.class, owner);                   // application type as a return type
        for (int i = 0; i < 3; i++) {
            assertIllegal(ByParam.class, owner);                // checked once, same answer
        }
        assertWarnings(0);
    }

    private void assertIllegal(Class<?> iface, Object obj) {
        try {
            dyn.as(iface, obj);
            fail("expected IllegalArgumentException for " + iface);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(iface.getName()));
        }
    }

    @Test
    public void testProxyForwardsCallsToReceiver() {
        Owner owner = new Owner("ann");

        Person p = dyn.as(Person.class, owner);

        assertEquals("ann", p.name());
        assertEquals("hi bob;hi bob;", p.greet("bob", 2));
        assertEquals(42L, p.id());
        p.touch();
        p.touch();
        assertEquals(2, owner.touched);
        assertWarnings(0);
    }

    @Test
    public void testPrimitiveReturnOfMissingMethodIsDefault() {
        Person p = dyn.as(Person.class, new Owner("ann"));   // Owner has no age() or adult()

        for (int i = 0; i < 3; i++) {
            assertEquals(0, p.age());
            assertFalse(p.adult());
        }
        assertWarnings(2);
    }

    @Test
    public void testLocalInterfaceReturnIsWrapped() {
        Person p = dyn.as(Person.class, new Owner("ann"));

        Pet pet = p.pet();

        assertNotNull(pet);
        assertEquals("rex", pet.name());
        assertFalse(pet instanceof Dog);
        assertWarnings(0);
    }

    @Test
    public void testProxyObjectMethodsGoToReceiver() {
        Owner owner = new Owner("ann");
        Person p = dyn.as(Person.class, owner);

        assertEquals(owner.toString(), p.toString());
        assertEquals(owner.hashCode(), p.hashCode());
        assertTrue(p.equals(owner));
        assertFalse(p.equals("x"));
    }

    @Test
    public void testProxyNeverThrowsOnTargetFailure() {
        Person p = dyn.as(Person.class, new Impl());   // Impl: no name(), no pet()

        for (int i = 0; i < 3; i++) {
            assertNull(p.name());
            assertNull(p.pet());
            p.touch();
        }
        assertWarnings(3);
    }
}
