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
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import javax.naming.AuthenticationException;
import javax.naming.CompositeName;
import javax.naming.Context;
import javax.naming.directory.BasicAttributes;
import javax.naming.directory.SearchControls;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code ldap} (JNDI): {@code LDAP_SEARCH} and {@code LDAP_BIND} on records filled with real JDK argument objects,
 * the guard {@code ldap}, the obsolete {@code ldap.trace} and {@code ldap.instrument}.
 */
public class LdapModuleUnitTest {

    private static final String SECRET = "s3cr3t-Pa55";
    private static final String BIND_DN = "uid=jdoe,ou=people,dc=example,dc=com";

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(String... props) {
        if (fixture != null) {
            fixture.close();
        }
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules("ldap");
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        return fixture;
    }

    private Map<String, Object> run(String sdef, Throwable error, Object... fields) {
        if (fixture == null) {
            start();
        }
        Map<String, Object> rec = new HashMap<String, Object>();
        for (int i = 0; i < fields.length; i += 2) {
            rec.put((String) fields[i], fields[i + 1]);
        }
        rec.put("T", 2000000L);
        if (error != null) {
            rec.put("ERR", error);
            return fixture.run(sdef, rec, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);
        }
        return fixture.run(sdef, rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
    }

    private static Hashtable<String, Object> env(String url) {
        Hashtable<String, Object> env = new Hashtable<String, Object>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
        if (url != null) {
            env.put(Context.PROVIDER_URL, url);
        }
        env.put(Context.SECURITY_AUTHENTICATION, "simple");
        env.put(Context.SECURITY_PRINCIPAL, BIND_DN);
        env.put(Context.SECURITY_CREDENTIALS, SECRET);
        return env;
    }

    /** (d): no attribute value holds a DN other than the search base, a principal or a password. */
    private void assertNoSecrets(Map<String, Object> attrs) {
        for (Map.Entry<String, Object> e : attrs.entrySet()) {
            String v = String.valueOf(e.getValue());
            assertFalse(e.getKey() + "=" + v, v.contains(SECRET));
            assertFalse(e.getKey() + "=" + v, v.contains("jdoe"));
        }
        for (String name : new String[]{"ldap.bind_dn", "db.user", "db.statement", "db.instance"}) {
            assertFalse(name, attrs.containsKey(name));
        }
    }

    @Test
    public void searchIsADbSpanWithBaseAndSanitisedFilter() {
        run("LDAP_SEARCH", null, "BASE", "ou=people,dc=example,dc=com", "FILTER", "(&(objectClass=person)(uid=jdoe))");

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("db", fixture.traceType());
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("search", a.get("db.operation.name"));
        assertEquals("ou=people,dc=example,dc=com", a.get("ldap.base_dn"));
        assertEquals("(&(objectClass=?)(uid=?))", a.get("db.query.text"));
        assertNoSecrets(a);
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search]"));
        assertEquals("a JNDI search knows no server", 1L, fixture.zabbix("db.client.calls[ldap,,search,,]"));
        assertEquals(0L, fixture.zabbix("db.client.calls[ldap,,search,,ldap1.example.com]"));
    }

    /** (c): {@code search(String, Attributes)}: the matching attributes are no filter and are not recorded. */
    @Test
    public void searchByAttributesRecordsNoAttributeValue() {
        BasicAttributes match = new BasicAttributes("uid", "jdoe");
        match.put("userPassword", SECRET);
        run("LDAP_SEARCH", null, "BASE", "ou=people,dc=example,dc=com", "FILTER", match);

        Map<String, Object> a = fixture.traceAttrs();
        assertFalse(a.containsKey("db.query.text"));
        assertEquals("ou=people,dc=example,dc=com", a.get("ldap.base_dn"));
        assertNoSecrets(a);
    }

    /** (c): {@code search(Name, filterExpr, filterArgs, ctls)}: placeholders stay masked, the arguments are never read. */
    @Test
    public void searchWithFilterArgumentsRecordsNoArgument() throws Exception {
        run("LDAP_SEARCH", null, "BASE", new CompositeName("ou=people,dc=example,dc=com"),
            "FILTER", "(&(uid={0})(userPassword={1}))");

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("(&(uid=?)(userPassword=?))", a.get("db.query.text"));
        assertEquals("ou=people,dc=example,dc=com", a.get("ldap.base_dn"));
        assertNoSecrets(a);
        SpyDefinition sdef = fixture.sdefs().get("LDAP_SEARCH");
        assertEquals("only base and filter are fetched", "[SpyArgProbe(BASE, 1), SpyArgProbe(FILTER, 2)]",
            argProbes(sdef).toString());
    }

    private static List<Object> argProbes(SpyDefinition sdef) {
        List<Object> ret = new ArrayList<Object>();
        for (Object p : sdef.getProbes(Spy.ON_ENTER)) {
            if (p instanceof com.jitlogic.zorka.core.spy.SpyArgProbe) {
                ret.add(p);
            }
        }
        ret.sort((x, y) -> x.toString().compareTo(y.toString()));
        return ret;
    }

    @Test
    public void searchMatchesEveryOverloadOfInitialDirContext() {
        start();
        List<SpyMatcher> m = fixture.sdefs().get("LDAP_SEARCH").getMatcherSet().getMatchers();
        assertEquals(1, m.size());
        assertEquals("javax\\.naming\\.directory\\.InitialDirContext", m.get(0).getClassPattern().pattern());
        assertEquals("search", m.get(0).getMethodPattern().pattern());
        for (String desc : new String[]{
            "(Ljavax/naming/Name;Ljavax/naming/directory/Attributes;)Ljavax/naming/NamingEnumeration;",
            "(Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;Ljavax/naming/directory/SearchControls;)"
                + "Ljavax/naming/NamingEnumeration;"}) {
            assertTrue(desc, m.get(0).getSignaturePattern().matcher(desc).matches());
        }
    }

    @Test
    public void bindHasTheServerOfTheProviderUrlAndNoPrincipal() {
        run("LDAP_BIND", null, "ENV", env("ldaps://ldap1.example.com ldap://ldap2.example.com:1389"));

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("db", fixture.traceType());
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("bind", a.get("db.operation.name"));
        assertEquals("ldap1.example.com", a.get("server.address"));
        assertEquals(636, a.get("server.port"));
        assertFalse(a.containsKey("error.type"));
        assertNoSecrets(a);
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,bind]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,bind,,ldap1.example.com]"));
        assertEquals(0L, fixture.zabbix("db.client.errors[ldap,,bind]"));
    }

    @Test
    public void bindServerParsing() {
        Map<String, Object> rec = new HashMap<String, Object>();
        LdapProbes.serverOf("ldap://h:10389/dc=x", rec);
        assertEquals("h", rec.get("HOST"));
        assertEquals(10389, rec.get("PORT"));

        rec.clear();
        LdapProbes.serverOf("ldap://h2", rec);
        assertEquals(389, rec.get("PORT"));

        rec.clear();
        LdapProbes.serverOf("not a :// url", rec);
        assertTrue(rec.isEmpty());

        rec.clear();
        LdapProbes.serverOf("   ", rec);
        assertTrue(rec.isEmpty());
    }

    @Test
    public void bindWithoutProviderUrlHasNoServer() {
        run("LDAP_BIND", null, "ENV", env(null));
        assertNull(fixture.traceAttrs().get("server.address"));
    }

    /** (b) JNDI: a wrong password is {@code invalid_credentials}, the Span and the metric record are errors. */
    @Test
    public void failedBindIsInvalidCredentials() {
        Map<String, Object> r = run("LDAP_BIND", new AuthenticationException("[LDAP: error code 49 - Invalid Credentials]"),
            "ENV", env("ldap://ldap.example.com"));

        assertEquals(LdapProbes.INVALID_CREDENTIALS, r.get(Spy.ERROR_TYPE));
        assertEquals(LdapProbes.INVALID_CREDENTIALS, fixture.traceAttrs().get("error.type"));
        assertNoSecrets(fixture.traceAttrs());
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap,,bind]"));
    }

    @Test
    public void otherFailureHasTheExceptionClass() {
        Map<String, Object> r = run("LDAP_SEARCH", new javax.naming.NameNotFoundException("no such object"),
            "BASE", "dc=example,dc=com", "FILTER", "(cn=x)");

        assertEquals("javax.naming.NameNotFoundException", r.get(Spy.ERROR_TYPE));
        assertEquals("javax.naming.NameNotFoundException", fixture.traceAttrs().get("error.type"));
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap,,search]"));
    }

    @Test
    public void probesHaveGroupAndGuardLdap() {
        start();
        for (String name : new String[]{"LDAP_SEARCH", "LDAP_BIND"}) {
            SpyDefinition sdef = fixture.sdefs().get(name);
            assertEquals(name, "ldap", sdef.getGroup());
            assertEquals(name, "ldap", sdef.getGuard());
        }
        assertFalse(fixture.sdefs().containsKey("LDAP_SEARCH_ATTRS"));
    }

    /** One Span per logical operation: a search inside the connect of a context is not a second Span. */
    @Test
    public void nestedJndiCallsGiveOneSpan() throws Throwable {
        start();
        final NestedCalls calls = new NestedCalls(fixture);
        calls.call("LDAP_BIND", "com.sun.jndi.ldap.LdapCtxFactory", "getInitialContext",
            new Object[]{null, env("ldap://ldap.example.com")},
            () -> calls.call("LDAP_SEARCH", "javax.naming.directory.InitialDirContext", "search",
                new Object[]{null, "dc=example,dc=com", "(uid=jdoe)", new SearchControls()}, null));

        assertEquals(calls.spans().toString(), 1, calls.spans().size());
        assertEquals("bind", calls.spans().get(0).attrs.get("db.operation.name"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap]"));
    }

    /** (e) */
    @Test
    public void obsoleteTraceKeyWarnsOnce() {
        try (LogCapture log = LogCapture.start()) {
            start("ldap.trace", "no");
            List<String> w = new ArrayList<String>();
            for (String l : log.lines(ZorkaLogLevel.WARN)) {
                if (l.contains("'ldap.trace'")) {
                    w.add(l);
                }
            }
            assertEquals(w.toString(), 1, w.size());
            assertTrue(w.get(0), w.get(0).contains("is obsolete and ignored"));
            assertTrue(w.get(0), w.get(0).contains("ldap.instrument"));
        }
        assertTrue("ldap.trace changes nothing", fixture.sdefs().containsKey("LDAP_SEARCH"));
        run("LDAP_SEARCH", null, "BASE", "dc=x", "FILTER", "(cn=a)");
        assertEquals("db", fixture.traceType());
    }

    /** (e) */
    @Test
    public void instrumentNoRegistersNoProbeAndNoSeries() {
        start("ldap.instrument", "no");
        assertFalse(fixture.sdefs().containsKey("LDAP_SEARCH"));
        assertFalse(fixture.sdefs().containsKey("LDAP_BIND"));
        assertNull(fixture.agent().getMetricStore().find("db.client.operation.duration"));
    }

    @Test
    public void withoutTracerOnlyTheMetric() {
        if (fixture != null) {
            fixture.close();
        }
        fixture = InstrumentFixture.builder().tracer(false).modules("ldap").start();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("BASE", "dc=x");
        rec.put("FILTER", "(cn=a)");
        rec.put("T", 1000L);
        fixture.run("LDAP_SEARCH", rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
        assertNull(fixture.traceType());
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search]"));
    }
}
