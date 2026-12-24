package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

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

    @Test
    public void glassfishTriggerFiresOnlyOnGlassfishServerClasses() {
        ModuleCatalog.Entry glassfish = entry("servers/glassfish");

        // Grizzly, Jersey and HK2 classes are loaded by plain Grizzly and Jersey apps too; they must not select GlassFish.
        assertFalse(fires(glassfish, "org.glassfish.grizzly.http.server.HttpHandler"));
        assertFalse(fires(glassfish, "org.glassfish.jersey.server.ApplicationHandler"));
        assertFalse(fires(glassfish, "org.glassfish.hk2.api.ServiceLocator"));

        assertTrue(fires(glassfish, "com.sun.enterprise.glassfish.bootstrap.ASMain"));
    }

    @Test
    public void loggingTriggersFireOnTheHookedClassesOfBothBackends() {
        ModuleCatalog.Entry logging = entry("logging");

        assertTrue(fires(logging, "ch.qos.logback.classic.Logger"));
        assertTrue(fires(logging, "org.apache.logging.log4j.core.config.LoggerConfig"));
        // the APIs alone dispatch nothing
        assertFalse(fires(logging, "org.apache.logging.log4j.LogManager"));
        assertFalse(fires(logging, "org.slf4j.LoggerFactory"));
    }

    @Test
    public void schedulingTriggerFiresOnTheClassesOfBothFormsOfScheduled() {
        ModuleCatalog.Entry scheduling = entry("spring/scheduling");

        assertTrue(fires(scheduling, "org.springframework.scheduling.support.ScheduledMethodRunnable"));
        assertTrue(fires(scheduling, "org.springframework.scheduling.annotation.ScheduledAnnotationReactiveSupport"));
        assertFalse(fires(scheduling, "org.springframework.cache.Cache"));
    }

    @Test
    public void batchTriggerFiresOnSpringBatchOnly() {
        ModuleCatalog.Entry batch = entry("spring/batch");

        assertTrue(fires(batch, "org.springframework.batch.core.job.AbstractJob"));
        assertFalse(fires(batch, "org.springframework.boot.batch.autoconfigure.BatchAutoConfiguration"));
    }

    @Test
    public void taskTriggerFiresOnSpringCloudTaskOnly() {
        ModuleCatalog.Entry task = entry("spring/task");

        assertTrue(fires(task, "org.springframework.cloud.task.listener.TaskLifecycleListener"));
        assertFalse(fires(task, "org.springframework.cloud.stream.binder.Binder"));
        assertFalse(fires(task, "org.springframework.core.task.TaskExecutor"));
    }

    /** The entry of the built-in catalog with this id; fails without one. */
    private static ModuleCatalog.Entry entry(String id) {
        ModuleCatalog.Entry found = null;
        for (ModuleCatalog.Entry e : BuiltinModules.catalog().entries()) {
            if (id.equals(e.id())) {
                found = e;
            }
        }
        assertNotNull(id + " must be in the built-in catalog", found);
        return found;
    }

    // Same test as ModuleRegistry.probe: a class matches an entry when one of its triggers is a prefix of the class name.
    private static boolean fires(ModuleCatalog.Entry entry, String className) {
        for (String prefix : entry.triggers()) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
