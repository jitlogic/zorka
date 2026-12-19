package com.jitlogic.zorka.core.test.ext.fixtures.nsext;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Catalog of the {@code nsext} fixture with aliases: {@code nsext/old} is in the namespace, {@code other/old} and
 * {@code nsext/o2} (to {@code other/b}) are not.
 */
public class NsAliasCatalog implements ModuleCatalog {
    @Override
    public List<Entry> entries() {
        return Arrays.asList(
                ModuleCatalog.entry("nsext/a", "com.jitlogic.zorka.core.test.ext.fixtures.nsext.NsModule", NsModule::new));
    }

    @Override
    public Map<String, String> aliases() {
        Map<String, String> aliases = new LinkedHashMap<String, String>();
        aliases.put("nsext/old", "nsext/a");
        aliases.put("other/old", "nsext/a");
        aliases.put("nsext/o2", "other/b");
        return aliases;
    }
}
