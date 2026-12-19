package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/** The bundled Zabbix templates only call Zabbix Keys that exist. */
public class ZabbixTemplateKeysUnitTest {

    /** Keys of the fixture templates. */
    public static class Keys {
        @ZabbixKey("test.two")
        public String two(String a, String b) {
            return a + b;
        }

        @ZabbixKey("test.none")
        public String none() {
            return "";
        }
    }

    /** Every key of every item of the bundled templates resolves with all built-in Modules created. */
    @Test
    public void bundledTemplatesResolve() {
        List<String> ids = new ArrayList<String>();
        for (ModuleCatalog.Entry e : BuiltinModules.catalog().entries()) {
            ids.add(e.id());
        }
        InstrumentFixture f = InstrumentFixture.builder().modules(ids.toArray(new String[0])).tracer(true).start();
        try {
            List<String> missing = new ArrayList<String>(ids);
            missing.removeAll(f.createdModules());
            assertEquals("Modules not created", "[]", missing.toString());

            List<TemplateKeyChecker.Failure> failures = TemplateKeyChecker.check(
                new File("../zorka-dist/src/templates"), f.agent().getZabbixKeyRegistry());
            assertEquals("Template keys that do not resolve:\n" + join(strings(failures)), 0, failures.size());
        } finally {
            f.close();
        }
    }

    @Test
    public void checkerFindsBrokenKeys() {
        ZabbixKeyRegistry keys = new ZabbixKeyRegistry();
        keys.registerCore(new Keys());

        List<TemplateKeyChecker.Failure> failures = TemplateKeyChecker.check(
            new File("src/test/resources/zabbix-templates"), keys);

        assertEquals(Arrays.asList(
            "zabbix2-items.xml: test.unknown[a]: unknown key",
            "zabbix2-items.xml: test.two[a]: wrong number of arguments: 1 (key takes 2)"),
            strings(failures));
    }

    @Test(expected = IllegalArgumentException.class)
    public void missingDirectoryFails() {
        TemplateKeyChecker.check(new File("no-such-directory"), new ZabbixKeyRegistry());
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append(l).append('\n');
        }
        return sb.toString();
    }

    private static List<String> strings(List<TemplateKeyChecker.Failure> failures) {
        List<String> ret = new ArrayList<String>();
        for (TemplateKeyChecker.Failure f : failures) {
            ret.add(f.toString());
        }
        return ret;
    }
}
