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
import com.jitlogic.zorka.core.dyn.GlueFactory;
import com.jitlogic.zorka.core.test.dyn.GlueFixtures.*;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Behaviour of {@code Dyn.as} with generated glue: binding, conversions, warnings, reuse.
 */
public class DynGlueUnitTest {

    private final List<String> warnings = new ArrayList<String>();

    private final DynImpl dyn = new DynImpl(warnings::add);

    private void assertWarnings(int expected) {
        assertEquals(warnings.toString(), expected, warnings.size());
    }

    // ---- as ---------------------------------------------------------------------------------------------------

    @Test
    public void testAsReturnsNullForNullAndTheObjectWhenItImplementsTheInterface() {
        PlainNamed plain = new PlainNamed();

        assertNull(dyn.as(Named.class, null));
        assertSame(plain, dyn.as(Named.class, plain));
        assertWarnings(0);
    }

    @Test
    public void testGlueIsNotAProxy() {
        PickNamed n = dyn.as(PickNamed.class, new PlainNamed());

        assertFalse(Proxy.isProxyClass(n.getClass()));
        assertEquals("plain", n.name());
        assertWarnings(0);
    }

    @Test
    public void testInterfaceMethodWrapGetsGlue() {
        Wrapper w = dyn.as(Wrapper.class, new Boxer());

        assertFalse(Proxy.isProxyClass(w.getClass()));
        assertEquals("[x]", w.wrap("x"));
        assertFalse(w instanceof GlueFactory);
        assertWarnings(0);
    }

    // ---- binding ----------------------------------------------------------------------------------------------

    @Test
    public void testExactDescriptorWinsAmongOverloads() {
        Overloads o = new Overloads();

        for (int i = 0; i < 3; i++) {
            assertEquals("S", dyn.as(PickString.class, o).pick("a"));
            assertEquals("I", dyn.as(PickInteger.class, o).pick(1));
            assertEquals("O", dyn.as(PickObject.class, o).pick("a"));
            assertEquals(5, dyn.as(Adder.class, o).add(2, 3));
        }
        assertWarnings(0);
    }

    @Test
    public void testSameGlueClassForTwoReceiversOfOneClass() {
        Adder a = dyn.as(Adder.class, new Overloads());
        Adder b = dyn.as(Adder.class, new Overloads());

        assertNotSame(a, b);
        assertSame(a.getClass(), b.getClass());
    }

    @Test
    public void testNonPublicClassThroughPublicInterfaceAndPublicSuperclass() {
        assertEquals("hidden", dyn.as(PickNamed.class, GlueFixtures.hiddenImpl()).name());
        assertEquals("base", dyn.as(PickNamed.class, GlueFixtures.hiddenChild()).name());
        assertWarnings(0);
    }

    /** Not a subtype of anything the receivers implement. */
    public interface PickNamed {
        String name();
    }

    @Test
    public void testReceiverFromTheBootstrapLoader() {
        List<Object> list = new ArrayList<Object>(Arrays.asList("a", "b", "c"));

        ListView v = dyn.as(ListView.class, list);

        assertEquals(3, v.size());
        assertEquals("b", v.get(1));
        assertFalse(Proxy.isProxyClass(v.getClass()));
        assertWarnings(0);
    }

    @Test
    public void testTargetExceptionReturnsDefaultWithOneWarning() {
        Failing f = dyn.as(Failing.class, new Thrower());

        for (int i = 0; i < 3; i++) {
            assertNull(f.boom());
            assertEquals(0, f.count());
        }
        assertWarnings(2);
        assertTrue(warnings.toString(), warnings.get(0).contains("boom") || warnings.get(1).contains("boom"));
    }

    @Test
    public void testTargetExceptionThatCannotBePrintedReturnsDefaultWithOneWarning() {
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

    // ---- conversions ------------------------------------------------------------------------------------------

    @Test
    public void testBoxingAndUnboxingInBothDirections() {
        Converted c = dyn.as(Converted.class, new ConvReceiver());

        for (int i = 0; i < 3; i++) {
            assertEquals(5, c.inc(4));                  // int -> Integer, Integer -> int
            assertEquals(6, c.twice(3));                // Integer -> int
            assertEquals(0, c.twice(null));             // null -> 0
            assertEquals(0, c.nothing());               // null Integer -> 0
            assertFalse(c.noBool());                    // null Boolean -> false
            assertFalse(c.negate(true));
            assertTrue(c.negate(false));
            assertEquals(12.5, c.scale(2.5, 5L), 0.0);  // double/long take two slots each
            assertEquals(15L, c.big(10L, 5));
            assertEquals(7, c.boxed());                 // int -> Object
        }
        assertWarnings(0);
    }

    @Test
    public void testObjectParameterIsCastToTheApplicationType() {
        Converted c = dyn.as(Converted.class, new ConvReceiver());

        for (int i = 0; i < 3; i++) {
            assertEquals("ann", c.nameOf(new AppType("ann")));
            assertEquals("ABC", c.upper("abc"));
        }
        assertWarnings(0);
    }

    @Test
    public void testWrongTypeOfObjectParameterReturnsDefaultWithOneWarning() {
        Converted c = dyn.as(Converted.class, new ConvReceiver());

        for (int i = 0; i < 3; i++) {
            assertNull(c.nameOf("not an AppType"));
        }
        assertWarnings(1);
        assertTrue(warnings.toString(), warnings.get(0).contains("nameOf"));
    }

    @Test
    public void testVoidAndObjectReturns() {
        ConvReceiver r = new ConvReceiver();
        Converted c = dyn.as(Converted.class, r);

        c.touch();
        c.touch();
        c.swallowLong();   // a long result discarded
        Object made = c.make();

        assertEquals(2, r.touched);
        assertTrue(made instanceof AppType);
        assertEquals("made", ((AppType) made).name);
        assertEquals("text", c.text().toString());
        assertWarnings(0);
    }

    @Test
    public void testLocalInterfaceReturnIsGlueAgain() {
        Converted c = dyn.as(Converted.class, new ConvReceiver());

        Pet pet = c.pet();

        assertFalse(((Object) pet) instanceof Dog);
        assertFalse(Proxy.isProxyClass(pet.getClass()));
        assertEquals("rex", pet.name());
        assertNull(c.noPet());
        assertWarnings(0);
    }

    // ---- reflective methods -----------------------------------------------------------------------------------

    @Test
    public void testMissingMethodsAndAmbiguousOverloadsAreGluedReflectivelyWithOneWarning() {
        Reflective r = dyn.as(Reflective.class, new TwoOverloads());

        for (int i = 0; i < 3; i++) {
            assertEquals("Sx", r.over("x"));
            assertEquals("I1", r.over(1));
            assertNull(r.missing());
            assertEquals(0, r.missingInt());
        }
        assertWarnings(3);   // over (ambiguous), missing, missingInt
        assertTrue(warnings.toString(), warnings.toString().contains("ambiguous"));
    }

    @Test
    public void testReflectiveMethodWithNoMatchingArgumentsWarnsOnce() {
        Wrongly w = dyn.as(Wrongly.class, new TwoOverloads());

        for (int i = 0; i < 3; i++) {
            assertNull(w.over(2.5));
        }
        assertWarnings(2);   // ambiguous at build time, no method accepts a Double
    }

    @Test
    public void testCovariantOverrideBindsDirectlyNotToItsBridge() {
        CovariantSupplier s = new CovariantSupplier();

        CharSequenceGet g = dyn.as(CharSequenceGet.class, s);
        for (int i = 0; i < 3; i++) {
            assertEquals("cov", g.get());
        }
        VoidGet v = dyn.as(VoidGet.class, s);
        v.get();

        assertFalse(Proxy.isProxyClass(g.getClass()));
        assertEquals(4, s.calls);
        assertWarnings(0);   // a reflective binding warns once at build time: no warning means a direct call
    }

    @Test
    public void testObjectMethodsGoToTheReceiver() {
        PlainNamed plain = new PlainNamed();
        PickNamed n = dyn.as(PickNamed.class, plain);

        assertEquals(plain.toString(), n.toString());
        assertEquals(plain.hashCode(), n.hashCode());
        assertTrue(n.equals(plain));
        assertFalse(n.equals("x"));
        assertWarnings(0);
    }

    // ---- interfaces from another loader, interface checks ------------------------------------------------------

    /** public interface ext.Greeter { String greet(String who); } */
    private static byte[] greeterBytes() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, "ext/Greeter", null,
                "java/lang/Object", null);
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "greet", "(Ljava/lang/String;)Ljava/lang/String;", null,
                null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    public void testInterfaceFromAnotherLoaderBoundToReceiverFromThisOne() throws Exception {
        Class<?> greeter = new RecordingClassLoader(getClass().getClassLoader()).define("ext.Greeter", greeterBytes());
        assertNotSame(getClass().getClassLoader(), greeter.getClassLoader());

        Object g = dyn.as(greeter, new Greets());

        assertTrue(greeter.isInstance(g));
        assertFalse(Proxy.isProxyClass(g.getClass()));
        assertEquals("hello bob", greeter.getMethod("greet", String.class).invoke(g, "bob"));
        assertWarnings(0);
    }

    @Test
    public void testBadInterfacesAreRejected() {
        try {
            dyn.as(DynFixtures.hiddenInterface(), new Greets());
            fail("not public");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not public"));
        }
        try {
            dyn.as(ArrayList.class, new Greets());
            fail("not an interface");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not an interface"));
        }
        try {
            dyn.as(DynFixtures.ByParam.class, new Greets());
            fail("application type");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("take"));
        }
        assertWarnings(0);
    }
}
