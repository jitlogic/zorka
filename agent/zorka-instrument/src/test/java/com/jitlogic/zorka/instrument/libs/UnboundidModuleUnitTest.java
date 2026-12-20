package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.core.spy.SpyArgProbe;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code libs/unboundid}: Spans and statistics of {@code UNBOUNDID_CONNECT}, {@code _BIND} and {@code _SEARCH}, on
 * records filled from fake request objects with the members of the real ones. The statistics share the metric
 * {@code db.client.operation.duration} with {@code ldap}.
 */
public class UnboundidModuleUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    /** {@code BindRequest} with the method the path {@code ${REQ.bindDN}} reads. */
    public static class FakeBindRequest {
        public String getBindDN() {
            return "uid=joe,ou=people,dc=example,dc=com";
        }
    }

    /** {@code SearchRequest} with the methods the paths {@code ${REQ.baseDN}} and {@code ${REQ.filter}} read. */
    public static class FakeSearchRequest {
        public String getBaseDN() {
            return "ou=people,dc=example,dc=com";
        }

        public String getFilter() {
            return "(cn=joe)";
        }
    }

    private Map<String, Object> run(String sdef, Throwable error, Object... fields) {
        if (fixture == null) {
            fixture = InstrumentFixture.builder().tracer(true).modules("ldap", "libs/unboundid").start();
        }
        Map<String, Object> rec = new HashMap<String, Object>();
        for (int i = 0; i < fields.length; i += 2) {
            rec.put((String) fields[i], fields[i + 1]);
        }
        rec.put("T", 3000000L);
        Map<String, Object> r;
        if (error != null) {
            rec.put("ERR", error);
            r = fixture.run(sdef, rec, Spy.ON_ENTER, Spy.ON_ERROR, Spy.ON_SUBMIT);
        } else {
            r = fixture.run(sdef, rec, Spy.ON_ENTER, Spy.ON_RETURN, Spy.ON_SUBMIT);
        }
        assertNotNull(r);
        for (String name : new String[]{"db.type", "db.instance", "db.statement", "db.user", "peer.host", "peer.port"}) {
            assertFalse(name, fixture.traceAttrs().containsKey(name));
        }
        return r;
    }

    @Test
    public void connectHasTheServer() {
        run("UNBOUNDID_CONNECT", null, "HOST", "ldap.example.com", "PORT", 389);

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("db", a.get("component"));
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("connect", a.get("db.operation.name"));
        assertEquals("ldap.example.com", a.get("server.address"));
        assertEquals(389, a.get("server.port"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,connect]"));
    }

    /**
     * All public {@code connect} overloads of {@code LDAPConnection} funnel into
     * {@code connect(String, InetAddress, int, int)}: only that one is matched (one Span and one count per connect),
     * and the host and the port are read from its arguments 1 and 3 (argument 2 is an {@code InetAddress}).
     */
    @Test
    public void connectMatchesOnlyTheFunnelMethodAndReadsHostAndPortFromIt() {
        run("UNBOUNDID_CONNECT", null, "HOST", "ldap.example.com", "PORT", 636);
        SpyDefinition sdef = fixture.sdefs().get("UNBOUNDID_CONNECT");

        List<SpyMatcher> matchers = sdef.getMatcherSet().getMatchers();
        assertEquals(1, matchers.size());
        assertEquals("connect", matchers.get(0).getMethodPattern().pattern());
        assertTrue(matchers.get(0).getSignaturePattern().matcher("(Ljava/lang/String;Ljava/net/InetAddress;II)V").matches());
        assertFalse(matchers.get(0).getSignaturePattern().matcher("(Ljava/lang/String;II)V").matches());
        assertFalse(matchers.get(0).getSignaturePattern().matcher("(Ljava/net/InetAddress;II)V").matches());
        assertFalse(matchers.get(0).getSignaturePattern().matcher("(Ljava/lang/String;I)V").matches());

        Map<String, Integer> args = new HashMap<String, Integer>();
        for (Object probe : sdef.getProbes(Spy.ON_ENTER)) {
            if (probe instanceof SpyArgProbe) {
                args.put(((SpyArgProbe) probe).toString().replaceAll(".*\\((\\w+), .*", "$1"),
                    ((SpyArgProbe) probe).getArgIndex());
            }
        }
        assertEquals(Integer.valueOf(1), args.get("HOST"));
        assertEquals(Integer.valueOf(3), args.get("PORT"));

        assertEquals("ldap.example.com", fixture.traceAttrs().get("server.address"));
        assertEquals(636, fixture.traceAttrs().get("server.port"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,connect]"));
    }

    @Test
    public void bindHasTheBindDn() {
        run("UNBOUNDID_BIND", null, "REQ", new FakeBindRequest());

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("bind", a.get("db.operation.name"));
        assertEquals("uid=joe,ou=people,dc=example,dc=com", a.get("ldap.bind_dn"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,bind]"));
    }

    @Test
    public void searchHasBaseAndFilter() {
        run("UNBOUNDID_SEARCH", null, "REQ", new FakeSearchRequest());

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("search", a.get("db.operation.name"));
        assertEquals("ou=people,dc=example,dc=com", a.get("ldap.base_dn"));
        assertEquals("(cn=joe)", a.get("db.query.text"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search]"));
    }

    @Test
    public void operationsShareTheMetricWithTheJndiProbes() {
        run("UNBOUNDID_CONNECT", null, "HOST", "ldap.example.com", "PORT", 389);
        run("UNBOUNDID_BIND", null, "REQ", new FakeBindRequest());
        run("UNBOUNDID_SEARCH", null, "REQ", new FakeSearchRequest());
        run("LDAP_SEARCH", null, "NAME", "dc=example,dc=com", "FILTER", "(cn=ann)");

        assertEquals(4L, fixture.zabbix("db.client.calls[ldap]"));
        assertEquals(2L, fixture.zabbix("db.client.calls[ldap,,search]"));
        assertEquals(4L, fixture.zabbix("db.client.calls[]"));
    }

    @Test
    public void failedOperationCountsAsErrorWithTheExceptionClass() {
        Map<String, Object> r = run("UNBOUNDID_BIND", new IllegalStateException("denied"), "REQ", new FakeBindRequest());

        assertEquals("java.lang.IllegalStateException", r.get(Spy.ERROR_TYPE));
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,bind]"));
    }
}
