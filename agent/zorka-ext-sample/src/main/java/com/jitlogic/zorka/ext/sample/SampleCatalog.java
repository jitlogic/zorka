package com.jitlogic.zorka.ext.sample;

import com.jitlogic.zorka.api.ModuleCatalog;

import java.util.List;

/**
 * Catalog of the sample Extension, named by {@code Zorka-Extension-Catalog} in the jar manifest. Entries use a lambda
 * factory ({@code ctx -> new X(ctx)}, not {@code X::new}) so that the Module class is loaded only when the Module is
 * created, and the Module Trigger: the first load of a class under the prefix creates the Module.
 */
public class SampleCatalog implements ModuleCatalog {

    @Override
    public List<Entry> entries() {
        return ModuleCatalog.of(
                ModuleCatalog.entry("sample/tomcat", "com.jitlogic.zorka.ext.sample.TomcatSampleModule",
                        ctx -> new TomcatSampleModule(ctx), "org.apache.catalina.core.")).entries();
    }
}
