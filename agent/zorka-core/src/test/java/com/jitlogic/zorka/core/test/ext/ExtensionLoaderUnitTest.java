package com.jitlogic.zorka.core.test.ext;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionCatalog;
import com.jitlogic.zorka.core.ext.ExtensionClassLoader;
import com.jitlogic.zorka.core.ext.ExtensionManager;
import com.jitlogic.zorka.core.ext.ExtensionStatus;
import com.jitlogic.zorka.core.ext.policy.PolicyCheck;
import com.jitlogic.zorka.core.test.ext.support.BuiltinTestModules;
import com.jitlogic.zorka.core.test.ext.support.TestExtJar;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static com.jitlogic.zorka.core.test.ext.support.TestExtJar.FIXTURES;
import static org.junit.Assert.*;

/** Loading rules of a standalone {@link ExtensionManager} over a temporary Extension directory. */
public class ExtensionLoaderUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File dir;
    private Properties props;
    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;
    private long configErrors0;

    @Before
    public void setUp() throws Exception {
        dir = tmp.newFolder("ext");
        props = ZorkaConfig.defaultProperties(AgentConfig.DEFAULT_CONF_PATH);
        props.setProperty("zorka.home.dir", tmp.getRoot().getPath());
        props.setProperty("zorka.ext.dir", dir.getPath());
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
        configErrors0 = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    @After
    public void tearDown() {
        trapper.drain();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private ExtensionManager start(String extensions, String... kv) {
        props.setProperty("extensions", extensions);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            props.setProperty(kv[i], kv[i + 1]);
        }
        ExtensionManager m = new ExtensionManager(new AgentConfig(props));
        m.start();
        return m;
    }

    private File okJar(String file, String id) throws Exception {
        return TestExtJar.extension(dir, file, "okext", id, "OkCatalog");
    }

    private File okJar(String file, String id, String version, String catalog, String api) throws Exception {
        return TestExtJar.write(dir, file, "okext",
                "Zorka-Extension-Id", id, "Zorka-Extension-Version", version,
                "Zorka-Extension-Catalog", catalog, "Zorka-Api-Version", api);
    }

    private long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - configErrors0;
    }

    private List<String> logs(ZorkaLogLevel level, String text) {
        List<String> rslt = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == level && m.getMsg() != null && m.getMsg().contains(text)) {
                rslt.add(m.getMsg());
            }
        }
        return rslt;
    }

    private static final String OK_CATALOG = FIXTURES + ".okext.OkCatalog";

    private void assertRefused(ExtensionManager m, String id, String reasonPart) {
        Extension ext = m.extension(id);
        assertNotNull(ext);
        assertEquals(ExtensionStatus.REFUSED, ext.status());
        assertNull("no class loader for a refused Extension", ext.classLoader());
        assertNotNull(ext.reason());
        assertTrue(ext.reason(), ext.reason().contains(reasonPart));
        assertEquals(1, ext.configErrors());
        for (ModuleCatalog c : m.catalogs()) {
            assertNotSame("catalog withheld for a refused Extension", ext, ((ExtensionCatalog) c).extension());
        }
    }

    private File okJarWithClassPath(String classPath) throws Exception {
        File lib = new File(dir, "lib");
        assertTrue(lib.mkdirs()); // the scan is not recursive: lib/bad.jar is not an Extension of its own
        TestExtJar.extension(lib, "bad.jar", "badext", "badext", "BadCatalog");
        return TestExtJar.write(dir, "okext.jar", "okext",
                "Zorka-Extension-Id", "okext", "Zorka-Extension-Version", "1.2.3",
                "Zorka-Extension-Catalog", OK_CATALOG, "Zorka-Api-Version", "1.0",
                "Class-Path", classPath);
    }

    @Test
    public void classPathIsRefused() throws Exception {
        okJarWithClassPath("lib/bad.jar");
        ExtensionManager m = start("okext");

        assertRefused(m, "okext", "Class-Path");
        assertTrue(m.extension("okext").reason(), m.extension("okext").reason().contains("lib/bad.jar"));
        assertEquals(1, configErrors());
        assertEquals(1, logs(ZorkaLogLevel.ERROR, "Class-Path").size());
    }

    @Test
    public void classPathIsRefusedEvenWithPolicyWarn() throws Exception {
        okJarWithClassPath("lib/bad.jar");
        ExtensionManager m = start("okext", "ext.okext.policy", "warn");

        assertRefused(m, "okext", "Class-Path");
    }

    @Test
    public void blankClassPathIsAllowed() throws Exception {
        okJarWithClassPath("  ");
        ExtensionManager m = start("okext");

        assertEquals(ExtensionStatus.LOADED, m.extension("okext").status());
    }

    @Test
    public void jarIndexIsRefused() throws Exception {
        TestExtJar.addEntry(okJar("okext.jar", "okext"), "META-INF/INDEX.LIST",
                "JarIndex-Version: 1.0\n\nokext.jar\n".getBytes("UTF-8"));
        ExtensionManager m = start("okext");

        assertRefused(m, "okext", "INDEX.LIST");
    }

    @Test
    public void listedExtensionLoads() throws Exception {
        okJar("okext-1.2.3.jar", "okext");
        ExtensionManager m = start("okext");

        Extension ext = m.extension("okext");
        assertEquals(ExtensionStatus.LOADED, ext.status());
        assertEquals("1.2.3", ext.version());
        assertNull(ext.reason());
        assertEquals(0, ext.configErrors());
        assertTrue(ext.classLoader() instanceof ExtensionClassLoader);
        assertEquals(1, m.catalogs().size());
        assertEquals("okext/main", m.catalogs().get(0).entries().get(0).id());
        assertSame(ext.classLoader(), m.catalogs().get(0).entries().get(0).factory().getClass().getClassLoader());
        assertEquals(Collections.singletonList(ext), m.extensions());
        assertEquals(0, configErrors());
    }

    @Test
    public void notListedJarIsIgnoredAndNotListed() throws Exception {
        okJar("okext.jar", "okext");
        ExtensionManager m = start("");
        assertNull(m.extension("okext"));
        assertTrue(m.extensions().isEmpty());
        assertTrue(m.catalogs().isEmpty());
        assertEquals(0, configErrors());
    }

    @Test
    public void jarWithoutIdIsIgnored() throws Exception {
        okJar("noid.jar", null);
        ExtensionManager m = start("okext");
        assertRefused(m, "okext", "no jar");
        assertEquals(1, configErrors());
    }

    @Test
    public void missingJarIsRefused() {
        ExtensionManager m = start("nosuch");
        assertRefused(m, "nosuch", "no jar with Zorka-Extension-Id nosuch");
        assertEquals(1, configErrors());
        assertEquals(trapper.getAll().toString(), 1, logs(ZorkaLogLevel.ERROR, "refused").size());
    }

    @Test
    public void duplicateIdIsRefused() throws Exception {
        okJar("a.jar", "okext");
        okJar("b.jar", "okext");
        assertRefused(start("okext"), "okext", "duplicate");
    }

    @Test
    public void missingAttributesAreRefused() throws Exception {
        okJar("v.jar", "nover", null, OK_CATALOG, "1.0");
        okJar("c.jar", "nocat", "1", null, "1.0");
        okJar("a.jar", "noapi", "1", OK_CATALOG, null);
        ExtensionManager m = start("nover, nocat, noapi");
        assertRefused(m, "nover", "missing Zorka-Extension-Version");
        assertRefused(m, "nocat", "missing Zorka-Extension-Catalog");
        assertRefused(m, "noapi", "missing Zorka-Api-Version");
        assertEquals(3, configErrors());
    }

    @Test
    public void malformedAttributesAreRefused() throws Exception {
        okJar("i.jar", "Bad_Id", "1", OK_CATALOG, "1.0");
        okJar("c.jar", "badcat", "1", "not a class!", "1.0");
        okJar("a.jar", "badapi", "1", OK_CATALOG, "1");
        ExtensionManager m = start("Bad_Id, badcat, badapi");
        assertRefused(m, "Bad_Id", "malformed Zorka-Extension-Id");
        assertRefused(m, "badcat", "malformed Zorka-Extension-Catalog");
        assertRefused(m, "badapi", "malformed Zorka-Api-Version");
    }

    @Test
    public void incompatibleApiVersionsAreRefused() throws Exception {
        okJar("major.jar", "major", "1", OK_CATALOG, "2.0");
        okJar("minor.jar", "minor", "1", OK_CATALOG, "1.3");
        okJar("same.jar", "same", "1", OK_CATALOG, "1.2");
        okJar("previous.jar", "previous", "1", OK_CATALOG, "1.1");
        okJar("older.jar", "older", "1", OK_CATALOG, "1.0");
        ExtensionManager m = start("major, minor, same, previous, older");
        assertRefused(m, "major", "incompatible Zorka-Api-Version 2.0");
        assertRefused(m, "minor", "incompatible Zorka-Api-Version 1.3");
        assertEquals(ExtensionStatus.LOADED, m.extension("same").status());
        assertEquals(ExtensionStatus.LOADED, m.extension("previous").status());
        assertEquals(ExtensionStatus.LOADED, m.extension("older").status());
    }

    @Test
    public void unreadableJarIsRefused() throws Exception {
        TestExtJar.garbage(dir, "okext.jar");
        assertRefused(start("okext"), "okext", "unreadable jar okext.jar");
    }

    @Test
    public void strictPolicyRefusesAndLogsEveryViolation() throws Exception {
        File jar = TestExtJar.extension(dir, "badext.jar", "badext", "badext", "BadCatalog");
        int n = PolicyCheck.extensionPolicy().checkJar(jar).size();
        assertTrue(n >= 2);

        ExtensionManager m = start("badext");
        assertRefused(m, "badext", "policy violation");
        assertEquals(n, logs(ZorkaLogLevel.ERROR, "policy violation:").size());
        assertTrue(logs(ZorkaLogLevel.ERROR, "policy violation:").toString().contains("java.lang.System.exit"));
    }

    @Test
    public void warnPolicyLoadsAndWarnsPerViolation() throws Exception {
        File jar = TestExtJar.extension(dir, "badext.jar", "badext", "badext", "BadCatalog");
        int n = PolicyCheck.extensionPolicy().checkJar(jar).size();

        ExtensionManager m = start("badext", "ext.badext.policy", "warn");
        assertEquals(ExtensionStatus.LOADED, m.extension("badext").status());
        assertNotNull(m.extension("badext").classLoader());
        assertEquals(n, logs(ZorkaLogLevel.WARN, "policy violation:").size());
        assertTrue(logs(ZorkaLogLevel.ERROR, "policy violation:").isEmpty());
        assertEquals(0, configErrors());
    }

    @Test
    public void unknownPolicyValueIsStrictWithOneWarning() throws Exception {
        TestExtJar.extension(dir, "badext.jar", "badext", "badext", "BadCatalog");
        ExtensionManager m = start("badext", "ext.badext.policy", "lenient");
        assertRefused(m, "badext", "policy violation");
        assertEquals(1, logs(ZorkaLogLevel.WARN, "ext.badext.policy").size());
    }

    @Test
    public void catalogFailuresDisable() throws Exception {
        String[][] cases = {
                {"ctor", "ThrowingCatalog", "catalog ctor boom"},
                {"noctor", "ArgCatalog", "no public no-arg constructor"},
                {"notcat", "NotACatalog", "not a com.jitlogic.zorka.api.ModuleCatalog"},
                {"entries", "ThrowingEntriesCatalog", "entries boom"},
                {"missing", "NoSuchCatalog", "ClassNotFoundException"},
                {"linking", "LinkingCatalog", "NoClassDefFoundError"},
        };
        StringBuilder ids = new StringBuilder();
        for (String[] c : cases) {
            TestExtJar.write(dir, c[0] + ".jar", "failext",
                    "Zorka-Extension-Id", c[0], "Zorka-Extension-Version", "1",
                    "Zorka-Extension-Catalog", FIXTURES + ".failext." + c[1], "Zorka-Api-Version", "1.0");
            ids.append(ids.length() > 0 ? "," : "").append(c[0]);
            // LinkingCatalog's reference to a class missing from the jar is a policy violation: warn, as linkext.
            props.setProperty("ext." + c[0] + ".policy", "warn");
        }
        ExtensionManager m = start(ids.toString());
        for (String[] c : cases) {
            Extension ext = m.extension(c[0]);
            assertEquals(c[0], ExtensionStatus.DISABLED, ext.status());
            assertTrue(c[0] + ": " + ext.reason(), ext.reason().contains(c[2]));
            assertEquals(1, ext.configErrors());
        }
        assertTrue(m.catalogs().isEmpty());
        assertEquals(cases.length, configErrors());
    }

    @Test
    public void extensionsFollowListOrder() throws Exception {
        okJar("a.jar", "zeta");
        okJar("b.jar", "alpha");
        ExtensionManager m = start("zeta, nosuch, alpha");
        List<String> ids = new ArrayList<String>();
        for (Extension e : m.extensions()) {
            ids.add(e.id());
        }
        assertEquals(Arrays.asList("zeta", "nosuch", "alpha"), ids);
    }

    @Test
    public void attachRegistersClassPathCatalogWithoutLoader() throws Exception {
        okJar("okext.jar", "okext");
        ExtensionManager m = start("okext");
        ModuleCatalog cat = ModuleCatalog.of();
        Extension ext = m.attach("att", "0.1", cat);

        assertEquals(ExtensionStatus.LOADED, ext.status());
        assertEquals("0.1", ext.version());
        assertNull(ext.classLoader());
        assertSame(ext, m.extension("att"));
        assertEquals(2, m.catalogs().size());
        assertEquals("okext", m.extensions().get(0).id());
        assertEquals("att", m.extensions().get(1).id());
    }

    @Test
    public void listingTheIdOfAnAttachedExtensionLeavesItAttached() throws Exception {
        okJar("att.jar", "att");
        ExtensionManager m = start("");
        Extension ext = m.attach("att", "0.1", ModuleCatalog.of());

        props.setProperty("extensions", "att, nosuch");
        m.reload();

        assertEquals(ExtensionStatus.LOADED, ext.status());
        assertNull("the jar of that id is not loaded", ext.classLoader());
        assertEquals(0, ext.configErrors());
        assertEquals(1, m.catalogs().size());
        assertSame(ext, ((ExtensionCatalog) m.catalogs().get(0)).extension());
        assertTrue(m.catalogs().get(0).entries().isEmpty());
        assertEquals(1, logs(ZorkaLogLevel.WARN, "att").size());
        assertEquals("only nosuch is refused", 1, configErrors());
    }

    @Test
    public void entriesOutsideNamespaceOrShadowingBuiltinsAreRefusedAtEachRead() throws Exception {
        TestExtJar.extension(dir, "nsext.jar", "nsext", "nsext", "NsCatalog");
        props.setProperty("extensions", "nsext");
        ExtensionManager m = new ExtensionManager(new AgentConfig(props),
                Collections.singletonList(BuiltinTestModules.CATALOG));
        m.start();

        Extension ext = m.extension("nsext");
        assertEquals(ExtensionStatus.LOADED, ext.status());
        List<ModuleCatalog.Entry> entries = m.catalogs().get(0).entries();
        assertEquals(1, entries.size());
        assertEquals("nsext/a", entries.get(0).id());
        assertEquals(2, ext.configErrors());
        assertEquals(2, configErrors());
        assertEquals(1, logs(ZorkaLogLevel.ERROR, "'other/b' does not start with 'nsext/'").size());
        assertEquals(1, logs(ZorkaLogLevel.ERROR, "'nsext/builtin' is a built-in Module").size());

        // Every registry build reads the entries again, after the counters were reset.
        m.catalogs().get(0).entries();
        assertEquals(4, ext.configErrors());
    }

    @Test
    public void aliasesOutsideNamespaceAreRefusedAtEachRead() throws Exception {
        TestExtJar.extension(dir, "nsext.jar", "nsext", "nsext", "NsAliasCatalog");
        props.setProperty("extensions", "nsext");
        ExtensionManager m = new ExtensionManager(new AgentConfig(props),
                Collections.singletonList(BuiltinTestModules.CATALOG));
        m.start();

        Extension ext = m.extension("nsext");
        assertEquals(ExtensionStatus.LOADED, ext.status());
        Map<String, String> aliases = m.catalogs().get(0).aliases();
        assertEquals(Collections.singletonMap("nsext/old", "nsext/a"), aliases);
        assertEquals(2, ext.configErrors());
        assertEquals(2, configErrors());
        assertEquals(1, logs(ZorkaLogLevel.ERROR, "alias 'other/old' -> 'nsext/a' is not in 'nsext/'").size());
        assertEquals(1, logs(ZorkaLogLevel.ERROR, "alias 'nsext/o2' -> 'other/b' is not in 'nsext/'").size());
    }

    @Test
    public void withoutAnyDirectoryListedExtensionsAreRefusedWithOneMessage() throws Exception {
        props.remove("zorka.home.dir");
        for (String dirValue : new String[]{null, ""}) {
            if (dirValue == null) {
                props.remove("zorka.ext.dir");
            } else {
                props.setProperty("zorka.ext.dir", dirValue);
            }
            trapper.drain();
            long errors = configErrors();

            ExtensionManager m = start("a, b");
            m.reload();

            assertNull(m.extDir());
            for (String id : new String[]{"a", "b"}) {
                Extension ext = m.extension(id);
                assertEquals(ExtensionStatus.REFUSED, ext.status());
                assertEquals("no Extension directory: set zorka.ext.dir", ext.reason());
                assertEquals(0, ext.configErrors());
            }
            assertEquals(Collections.singletonList(
                    "extensions has no effect: there is no home directory. Set zorka.ext.dir."),
                    logs(ZorkaLogLevel.ERROR, ""));
            assertEquals(errors + 1, configErrors());
        }
    }

    @Test
    public void withoutHomeDirectoryTheExtensionDirectoryIsUsed() throws Exception {
        props.remove("zorka.home.dir");
        okJar("okext.jar", "okext");

        ExtensionManager m = start("okext");

        assertEquals(dir, m.extDir());
        assertEquals(ExtensionStatus.LOADED, m.extension("okext").status());
    }
}
