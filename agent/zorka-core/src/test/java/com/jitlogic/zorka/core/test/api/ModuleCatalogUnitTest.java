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

package com.jitlogic.zorka.core.test.api;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Catalog entries are the only behaviour of the API artifact: id and argument checks, order, immutability.
 */
public class ModuleCatalogUnitTest {

    private static class Dummy extends AgentModule {
        Dummy(ModuleContext ctx) {
            super(ctx);
        }
    }

    private static ModuleCatalog.Entry entry(String id, String... triggers) {
        return ModuleCatalog.entry(id, Dummy.class.getName(), ctx -> new Dummy(ctx), triggers);
    }

    @Test
    public void testValidIdsAreAccepted() {
        for (String id : Arrays.asList("init", "jdbc/pgsql", "libs/spring5", "sample/tomcat", "a.b", "a_b-c", "x1")) {
            assertEquals(id, entry(id).id());
        }
    }

    @Test
    public void testInvalidIdsAreRejected() {
        for (String id : Arrays.asList("Jdbc", "a//b", "/a", "a/", "", "a b", "a/B", null)) {
            try {
                entry(id);
                fail("id should be rejected: " + id);
            } catch (IllegalArgumentException e) {
                // expected
            }
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNullClassNameIsRejected() {
        ModuleCatalog.entry("a", null, ctx -> new Dummy(ctx));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNullFactoryIsRejected() {
        ModuleCatalog.entry("a", "x.A", null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNullTriggersArrayIsRejected() {
        ModuleCatalog.entry("a", "x.A", ctx -> new Dummy(ctx), (String[]) null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNullTriggerElementIsRejected() {
        ModuleCatalog.entry("a", "x.A", ctx -> new Dummy(ctx), "a.", null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNullEntryInCatalogIsRejected() {
        ModuleCatalog.of(entry("a"), null);
    }

    @Test
    public void testEntryExposesItsParts() {
        ModuleCatalog.Entry e = entry("jdbc/pgsql", "org.postgresql.", "com.pg.");

        assertEquals("jdbc/pgsql", e.id());
        assertEquals(Dummy.class.getName(), e.className());
        assertEquals(Arrays.asList("org.postgresql.", "com.pg."), e.triggers());
        assertNotNull(e.factory());
        assertEquals("jdbc/pgsql", e.toString());
    }

    @Test
    public void testEntryWithoutTriggersHasEmptyList() {
        assertTrue(entry("init").triggers().isEmpty());
    }

    @Test
    public void testTriggersAreCopiedAndUnmodifiable() {
        String[] triggers = {"a.", "b."};
        ModuleCatalog.Entry e = ModuleCatalog.entry("x", "x.X", ctx -> new Dummy(ctx), triggers);
        triggers[0] = "changed.";

        assertEquals(Arrays.asList("a.", "b."), e.triggers());
        try {
            e.triggers().add("c.");
            fail("triggers should be unmodifiable");
        } catch (UnsupportedOperationException ex) {
            // expected
        }
    }

    @Test
    public void testCatalogKeepsGivenOrderAndIsUnmodifiable() {
        ModuleCatalog.Entry a = entry("a"), b = entry("b"), c = entry("c");
        ModuleCatalog.Entry[] given = {c, a, b};

        ModuleCatalog catalog = ModuleCatalog.of(given);
        given[0] = null;

        List<ModuleCatalog.Entry> entries = catalog.entries();
        assertEquals(Arrays.asList(c, a, b), entries);
        try {
            entries.add(a);
            fail("entries should be unmodifiable");
        } catch (UnsupportedOperationException ex) {
            // expected
        }
    }

    @Test
    public void testEntriesCannotBeReplacedOrRemoved() {
        List<ModuleCatalog.Entry> entries = ModuleCatalog.of(entry("a")).entries();
        try {
            entries.set(0, entry("b"));
            fail("entries should be unmodifiable");
        } catch (UnsupportedOperationException ex) {
            // expected
        }
        try {
            entries.remove(0);
            fail("entries should be unmodifiable");
        } catch (UnsupportedOperationException ex) {
            // expected
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void testNullEntriesArrayIsRejected() {
        ModuleCatalog.of((ModuleCatalog.Entry[]) null);
    }

    @Test
    public void testEmptyCatalog() {
        assertTrue(ModuleCatalog.of().entries().isEmpty());
    }

    @Test(expected = NullPointerException.class)
    public void testModuleRequiresContext() {
        new Dummy(null);
    }
}
