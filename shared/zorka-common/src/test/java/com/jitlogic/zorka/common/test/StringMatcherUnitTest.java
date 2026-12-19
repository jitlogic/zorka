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


import com.jitlogic.zorka.common.util.StringMatcher;

import org.junit.Test;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Locale;

public class StringMatcherUnitTest {

    @Test
    public void testMatchCasesWithExcludeRules() throws Exception {
        StringMatcher m = new StringMatcher(null,
                Arrays.asList("aaa", "bbb", "~cc.*cc", "~ddd"));

        assertFalse(m.matches("aaa"));
        assertTrue(m.matches("aa"));
        assertFalse(m.matches("bbb"));
        assertTrue(m.matches("ccaac"));
        assertFalse(m.matches("ccaacc"));
        assertFalse(m.matches("ddd"));
    }


    @Test
    public void testMatchWithIncludeRules() throws Exception {
        StringMatcher m = new StringMatcher(
                Arrays.asList("~a.*"),
                Arrays.asList("aaa", "bbb"));

        assertTrue(m.matches("aa"));
        assertFalse(m.matches("aaa"));
        assertFalse(m.matches("bbb"));
        assertFalse(m.matches("ccc"));
    }


    @Test
    public void testDefaultMatchingIsCaseSensitive() throws Exception {
        StringMatcher ex = new StringMatcher(null, Arrays.asList("Authorization"));
        assertFalse(ex.matches("Authorization"));
        assertTrue(ex.matches("authorization"));

        StringMatcher re = new StringMatcher(Arrays.asList("~X-.*"), null);
        assertTrue(re.matches("X-a"));
        assertFalse(re.matches("x-a"));
    }


    @Test
    public void testIgnoreCaseExclude() throws Exception {
        StringMatcher m = new StringMatcher(null, Arrays.asList("Authorization"), true);
        assertFalse(m.matches("authorization"));
        assertFalse(m.matches("AUTHORIZATION"));
        assertFalse(m.matches("Authorization"));
        assertTrue(m.matches("Accept"));
    }


    @Test
    public void testIgnoreCaseInclude() throws Exception {
        StringMatcher m = new StringMatcher(Arrays.asList("Authorization", "~x-b3-.*"), null, true);
        assertTrue(m.matches("authorization"));
        assertTrue(m.matches("AUTHORIZATION"));
        assertTrue(m.matches("Authorization"));
        assertTrue(m.matches("X-B3-TraceId"));
        assertFalse(m.matches("Accept"));
        assertFalse(m.isInclusive());
    }


    @Test
    public void testIgnoreCaseRegexExclude() throws Exception {
        StringMatcher m = new StringMatcher(null, Arrays.asList("~x-b3-.*"), true);
        assertFalse(m.matches("X-B3-TraceId"));
        assertTrue(m.matches("X-Other"));
    }


    @Test
    public void testIgnoreCaseIndependentOfDefaultLocale() throws Exception {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            StringMatcher ex = new StringMatcher(null, Arrays.asList("Authorization", "If-Match", "~x-id-.*"), true);
            assertFalse(ex.matches("AUTHORIZATION"));
            assertFalse(ex.matches("authorization"));
            assertFalse(ex.matches("IF-MATCH"));
            assertFalse(ex.matches("if-match"));
            assertFalse(ex.matches("X-ID-A"));
            assertTrue(ex.matches("Accept"));
        } finally {
            Locale.setDefault(saved);
        }
    }

}
