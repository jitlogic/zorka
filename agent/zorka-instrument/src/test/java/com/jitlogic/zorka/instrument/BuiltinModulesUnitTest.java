package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class BuiltinModulesUnitTest {

    @Test
    public void catalogIdsAreUniqueAndSorted() {
        ModuleCatalog catalog = BuiltinModules.catalog();
        assertNotNull(catalog);
        List<String> ids = new ArrayList<String>();
        for (ModuleCatalog.Entry e : catalog.entries()) {
            ids.add(e.id());
        }
        List<String> sorted = new ArrayList<String>(ids);
        Collections.sort(sorted);
        assertEquals("catalog entries must be sorted by id", sorted, ids);
        Set<String> unique = new HashSet<String>(ids);
        assertEquals("catalog ids must be unique: " + ids, ids.size(), unique.size());
    }
}
