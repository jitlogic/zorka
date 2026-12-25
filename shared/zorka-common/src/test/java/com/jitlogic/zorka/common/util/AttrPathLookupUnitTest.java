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
package com.jitlogic.zorka.common.util;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import static org.junit.Assert.*;

/**
 * An {@link AttrPath} asks its {@link ReflectionCache} for a member only on the first read of a receiver class, found or
 * not. What it answers is the subject of {@code AttrPathUnitTest}.
 */
public class AttrPathLookupUnitTest {

    private final List<String> warnings = new ArrayList<String>();

    /** Lookups by name, in order. */
    private final List<String> lookups = new ArrayList<String>();

    private final ReflectionCache cache = new ReflectionCache(warnings::add) {
        @Override
        public Entry getter(Class<?> clazz, String name) {
            lookups.add(name);
            return super.getter(clazz, name);
        }

        @Override
        public Entry property(Class<?> clazz, String name) {
            lookups.add(name);
            return super.property(clazz, name);
        }

        @Override
        public Entry field(Class<?> clazz, String name) {
            lookups.add(name);
            return super.field(clazz, name);
        }

        @Override
        Entry fieldOfReportedProperty(Class<?> clazz, String name) {
            lookups.add(name);
            return super.fieldOfReportedProperty(clazz, name);
        }
    };

    public static class Customer {
        private final String tier;

        public Customer(String tier) {
            this.tier = tier;
        }

        public String getTier() {
            return tier;
        }
    }

    public static class Order {
        private final Customer customer;
        private final int items = 3;

        public Order(String tier) {
            this.customer = new Customer(tier);
        }

        public Customer customer() {
            return customer;
        }
    }

    public static class Quote {
        public String getCustomer() {
            return "none";
        }
    }

    /** Reads {@code obj} many times; only the first read may look members up. */
    private void once(String expected, Object obj, Object... keys) {
        AttrPath path = AttrPath.of(cache, keys);
        assertEquals(expected, String.valueOf(path.read(obj)));
        assertFalse("the first read looks the member up", lookups.isEmpty());
        lookups.clear();
        for (int i = 0; i < 1000; i++) {
            assertEquals(expected, String.valueOf(path.read(obj)));
        }
        assertEquals("lookups after the first read", 0, lookups.size());
    }

    @Test
    public void testMembersAreLookedUpOnce() {
        once("gold", new Order("gold"), "customer", "tier");
        once("gold", new Order("gold"), "customer()", "getTier()");
        once("3", new Order("gold"), "items");
        once("3", new Order("gold"), ".items");
    }

    @Test
    public void testMissesAreLookedUpOnce() {
        once("null", new Order("gold"), "absent");
        once("null", new Order("gold"), "absent()");
        once("null", new Order("gold"), ".absent");
        once("null", new Order("gold"), "customer", "absent");
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void testInaccessibleMembersAreLookedUpAndReportedOnce() {
        // a private field of a JDK class: inaccessible on JDK 16 and later
        ByteArrayInputStream in = new ByteArrayInputStream(new byte[]{1});
        Object count = ObjectInspector.get(new ReflectionCache(w -> { }), in, "count");
        String expected = String.valueOf(count);
        once(expected, in, "count");
        assertEquals(warnings.toString(), count == null ? 1 : 0, warnings.size());
    }

    @Test
    public void testInaccessibleGetterIsLookedUpAndReportedOnce() {
        // isDirty() of a JDK-internal class: public, but inaccessible on JDK 16 and later; so is the field behind it
        TimeZone zone = TimeZone.getTimeZone("UTC");
        assertEquals(ReflectionCache.Reason.INACCESSIBLE,
                new ReflectionCache(w -> { }).property(zone.getClass(), "dirty").reason());
        once("null", zone, "dirty");
        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.get(0), warnings.get(0).contains("isDirty()"));
    }

    @Test
    public void testObjectsOfOneClassShareTheLookupAndAnotherClassGetsItsOwn() {
        AttrPath path = AttrPath.of(cache, "customer", "tier");
        assertEquals("gold", path.read(new Order("gold")));
        assertNull(path.read(new Quote()));
        lookups.clear();
        for (int i = 0; i < 100; i++) {
            assertEquals("t" + i, path.read(new Order("t" + i)));
            assertNull(path.read(new Quote()));
        }
        assertEquals(0, lookups.size());
    }
}
