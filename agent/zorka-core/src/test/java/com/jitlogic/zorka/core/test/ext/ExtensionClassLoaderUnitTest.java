package com.jitlogic.zorka.core.test.ext;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.core.ext.ExtensionClassLoader;
import com.jitlogic.zorka.core.test.ext.support.TestExtJar;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.function.Supplier;

import static org.junit.Assert.*;

/** What an Extension sees through its class loader. Fixture classes are named by strings only. */
public class ExtensionClassLoaderUnitTest {

    private static final String OK = TestExtJar.FIXTURES + ".okext.";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private ExtensionClassLoader loader;

    @Before
    public void setUp() throws Exception {
        File jar = TestExtJar.extension(tmp.getRoot(), "okext.jar", "okext", "okext", "OkCatalog");
        loader = new ExtensionClassLoader("okext", jar.toURI().toURL());
    }

    @After
    public void tearDown() throws Exception {
        loader.close();
    }

    private void assertNotVisible(String name) {
        try {
            loader.loadClass(name);
            fail("Expected ClassNotFoundException for " + name);
        } catch (ClassNotFoundException e) {
            // expected
        }
    }

    @Test
    public void apiClassesAreTheAgentsOwn() throws Exception {
        assertSame(ModuleCatalog.class, loader.loadClass("com.jitlogic.zorka.api.ModuleCatalog"));
    }

    @Test
    public void jdkClassesIncludingJavaSqlLoad() throws Exception {
        assertSame(String.class, loader.loadClass("java.lang.String"));
        assertEquals("java.sql.Connection", loader.loadClass("java.sql.Connection").getName());
    }

    @Test
    public void ownClassesAreDefinedByTheExtensionLoader() throws Exception {
        Class<?> c = Class.forName(OK + "OkCatalog", true, loader);
        assertSame(loader, c.getClassLoader());
        assertTrue(ModuleCatalog.class.isAssignableFrom(c));
        ModuleCatalog cat = (ModuleCatalog) c.getDeclaredConstructor().newInstance();
        assertEquals("okext/main", cat.entries().get(0).id());
    }

    @Test
    public void ownClassLinksAgainstJavaSql() throws Exception {
        @SuppressWarnings("unchecked")
        Supplier<String> s = (Supplier<String>) Class.forName(OK + "OkSql", true, loader)
                .getDeclaredConstructor().newInstance();
        assertEquals("java.sql.Connection", s.get());
    }

    @Test
    public void agentAndApplicationClassesAreNotVisible() {
        assertNotVisible("com.jitlogic.zorka.core.AgentConfig");
        assertNotVisible("com.jitlogic.zorka.deps.asm.ClassReader");
        assertNotVisible("org.junit.Assert");
        assertNotVisible(ExtensionClassLoaderUnitTest.class.getName());
    }

    @Test
    public void parentHasNoResources() throws Exception {
        assertNull(loader.getResource("org/junit/Assert.class"));
        assertNull(loader.getResource("com/jitlogic/zorka/core/AgentConfig.class"));
        assertFalse(loader.getResources("org/junit/Assert.class").hasMoreElements());
        assertNotNull(loader.getResource(OK.replace('.', '/') + "OkCatalog.class"));
    }
}
