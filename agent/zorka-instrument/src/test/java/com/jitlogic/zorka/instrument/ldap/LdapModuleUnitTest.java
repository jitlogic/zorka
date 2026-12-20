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
package com.jitlogic.zorka.instrument.ldap;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

/**
 * {@code ldap}: the filter formatter of {@code LDAP_SEARCH_ATTRS} (the formatted filter becomes the attribute
 * {@code db.query.text}), and the Spans and statistics of its Probes, on records run through their chains.
 */
public class LdapModuleUnitTest {

    private final Map<String, Object> attrs = new HashMap<String, Object>();
    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private final Tracer tracer = (Tracer) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{Tracer.class}, (proxy, method, args) -> {
            if ("newAttr".equals(method.getName())) {
                attrs.put((String) args[0], args[1]);
                return null;
            }
            throw new UnsupportedOperationException(method.getName());
        });

    private Map<String, Object> record(String filter, Object... args) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("FILTER", filter);
        rec.put("ARGS", args);
        return rec;
    }

    @Test
    public void filterWithArgumentsIsFormattedIntoDbQueryText() {
        SpyProcessor formatter = LdapModule.argsFormatter(tracer);
        Map<String, Object> rec = record("(cn={0})", "joe");
        assertSame(rec, formatter.process(rec));
        assertEquals("(cn=joe)", attrs.get("db.query.text"));
        assertEquals(1, attrs.size()); // no FILTER attribute any more
    }

    @Test
    public void brokenFilterPatternIsRecordedWithItsArguments() {
        LdapModule.argsFormatter(tracer).process(record("(cn={0)", "joe"));
        assertEquals("<err> '(cn={0)' [joe, ]", attrs.get("db.query.text"));
        assertEquals(1, attrs.size());
    }

    @Test
    public void missingArgumentsDoNotFail() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("FILTER", "(cn=x)");
        assertSame(rec, LdapModule.argsFormatter(tracer).process(rec));
        assertEquals("(cn=x)", attrs.get("db.query.text"));

        Map<String, Object> broken = new HashMap<String, Object>();
        broken.put("FILTER", "(cn={0)");
        LdapModule.argsFormatter(tracer).process(broken);
        assertEquals("<err> '(cn={0)' []", attrs.get("db.query.text"));
    }

    // chains

    private Map<String, Object> search(String sdef, String base, String filter, Object[] filterArgs, Throwable error) {
        if (fixture == null) {
            fixture = InstrumentFixture.builder().tracer(true).modules("ldap").start();
        }
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("NAME", base);
        rec.put("FILTER", filter);
        if (filterArgs != null) {
            rec.put("ARGS", filterArgs);
        }
        rec.put("T", 2000000L);
        if (error != null) {
            rec.put("ERR", error);
            return fixture.run(sdef, rec, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);
        }
        return fixture.run(sdef, rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
    }

    private void assertNoOldNames() {
        for (String name : new String[]{"db.type", "db.instance", "db.statement", "db.user", "peer.host", "peer.port"}) {
            assertFalse(name, fixture.traceAttrs().containsKey(name));
        }
    }

    @Test
    public void searchIsADbSpanWithLdapAttributes() {
        assertNotNull(search("LDAP_SEARCH", "ou=people,dc=example,dc=com", "(cn=joe)", null, null));

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("db", a.get("component"));
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("search", a.get("db.operation.name"));
        assertEquals("ou=people,dc=example,dc=com", a.get("ldap.base_dn"));
        assertEquals("(cn=joe)", a.get("db.query.text"));
        assertNoOldNames();
    }

    @Test
    public void searchWithArgumentsFormatsTheFilter() {
        assertNotNull(search("LDAP_SEARCH_ATTRS", "dc=example,dc=com", "(cn={0})", new Object[]{"joe"}, null));

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("search", a.get("db.operation.name"));
        assertEquals("dc=example,dc=com", a.get("ldap.base_dn"));
        assertEquals("(cn=joe)", a.get("db.query.text"));
        assertNoOldNames();
    }

    @Test
    public void callsGoIntoTheDbClientMetricWithoutNamespace() {
        search("LDAP_SEARCH", "dc=example,dc=com", "(cn=joe)", null, null);
        search("LDAP_SEARCH", "dc=example,dc=com", "(cn=ann)", null, null);
        search("LDAP_SEARCH_ATTRS", "dc=example,dc=com", "(cn={0})", new Object[]{"joe"}, null);

        assertEquals(3L, fixture.zabbix("db.client.calls[ldap]"));
        assertEquals(3L, fixture.zabbix("db.client.calls[]"));
        assertEquals(3L, fixture.zabbix("db.client.calls[ldap,,search]"));
        assertEquals(0L, fixture.zabbix("db.client.calls[ldap,,bind]"));
        assertEquals("the base is no label", 0L, fixture.zabbix("db.client.calls[ldap,dc=example,dc=com]"));
        assertEquals(0L, fixture.zabbix("db.client.errors[ldap]"));
    }

    @Test
    public void failedSearchCountsAsErrorWithTheExceptionClass() {
        Map<String, Object> r = search("LDAP_SEARCH", "dc=example,dc=com", "(cn=joe)", null,
            new IllegalStateException("boom"));

        assertEquals("java.lang.IllegalStateException", r.get(Spy.ERROR_TYPE));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search]"));
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap]"));
    }
}
