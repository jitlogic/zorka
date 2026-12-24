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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.core.spy.PatternMatcherSet;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import org.junit.Test;

import static org.junit.Assert.*;

public class SpyMatcherToStringUnitTest {

    private static SpyMatcher matcher(String className, String methodName, String retType, String... argTypes) {
        return new SpyMatcher(SpyMatcher.BY_CLASS_NAME | SpyMatcher.BY_METHOD_NAME, 1,
                className, methodName, retType, argTypes);
    }

    private static String printedClassName(SpyMatcher m) {
        String s = m.toString();
        return s.substring(s.indexOf(": ") + 2, s.indexOf('/'));
    }

    @Test
    public void testNestedClassKeepsDollarAndSignatureDropsAnchor() {
        assertEquals("500: com.example.Outer$Inner/run  (**)V, [a=0x0001,f=0x0009]",
                matcher("com.example.Outer$Inner", "run", "void").toString());
    }

    @Test
    public void testRegexClassNamePrintsEscapedDollar() {
        assertEquals("com.example.Outer$Inner",
                printedClassName(matcher("~com\\.example\\.Outer\\$Inner", "run", null)));
    }

    @Test
    public void testNestedArgumentTypeKeepsDollar() {
        assertEquals("500: test.SomeClass/run  (Lcom/example/Outer$Inner;**)**, [a=0x0001,f=0x0009]",
                matcher("test.SomeClass", "run", null, "com.example.Outer$Inner").toString());
    }

    @Test
    public void testNameEndingWithDollarKeepsIt() {
        assertEquals("com.example.Outer$", printedClassName(matcher("com.example.Outer$", "run", null)));
    }

    @Test
    public void testRegexEndAnchorIsNotPrinted() {
        assertEquals("500: test.SomeClass/get**  (**)**, [a=0x0001,f=0x0009]",
                matcher("test.SomeClass", "~^get.*$", null).toString());
    }

    @Test
    public void testNestedClassNameRoundTrips() {
        SpyMatcher original = SpyMatcher.fromString("com.example.Outer$Inner");

        for (SpyMatcher m : new SpyMatcher[]{original, SpyMatcher.fromString(printedClassName(original))}) {
            PatternMatcherSet set = new PatternMatcherSet(m);
            assertTrue(set.classMatch("com.example.Outer$Inner"));
            assertFalse(set.classMatch("com.example.OuterInner"));
        }
    }
}
