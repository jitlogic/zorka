package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.core.spy.SpyArgProbe;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.instrument.ldap.LdapProbes;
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
 * records filled from fake SDK objects with the members of the real ones. The statistics share the metric
 * {@code db.client.operation.duration} and the group {@code ldap} with {@code ldap}.
 */
public class UnboundidModuleUnitTest {

    private static final String SECRET = "s3cr3t-Pa55";
    private static final String BIND_DN = "uid=jdoe,ou=people,dc=example,dc=com";

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    /** {@code ResultCode}. */
    public static class FakeResultCode {
        private final int code;

        FakeResultCode(int code) {
            this.code = code;
        }

        public int intValue() {
            return code;
        }
    }

    /** {@code LDAPConnection}. */
    public static class FakeConnection {
        public String getConnectedAddress() {
            return "ldap.example.com";
        }

        public int getConnectedPort() {
            return 1389;
        }
    }

    /** {@code SimpleBindRequest}. */
    public static class FakeBindRequest {
        public String getBindDN() {
            return BIND_DN;
        }

        public String getPassword() {
            return SECRET;
        }
    }

    /** {@code BindResult}. */
    public static class FakeBindResult {
        private final int code;

        FakeBindResult(int code) {
            this.code = code;
        }

        public FakeResultCode getResultCode() {
            return new FakeResultCode(code);
        }
    }

    /** {@code Filter}: {@code toString()} is its RFC 4515 text. */
    public static class FakeFilter {
        @Override
        public String toString() {
            return "(&(uid=jdoe)(userPassword=" + SECRET + "))";
        }
    }

    /** {@code SearchRequest}. */
    public static class FakeSearchRequest {
        public String getBaseDN() {
            return "ou=people,dc=example,dc=com";
        }

        public FakeFilter getFilter() {
            return new FakeFilter();
        }
    }

    /** {@code SearchResult}. */
    public static class FakeSearchResult {
        public FakeResultCode getResultCode() {
            return new FakeResultCode(0);
        }

        public int getEntryCount() {
            return 3;
        }
    }

    /** {@code LDAPException}. */
    public static class FakeLdapException extends Exception {
        private final int code;

        FakeLdapException(int code) {
            super("result " + code);
            this.code = code;
        }

        public FakeResultCode getResultCode() {
            return new FakeResultCode(code);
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
        assertNoSecrets(fixture.traceAttrs());
        return r;
    }

    /** (d): no bind DN and no password in any attribute. */
    private static void assertNoSecrets(Map<String, Object> attrs) {
        for (Map.Entry<String, Object> e : attrs.entrySet()) {
            String v = String.valueOf(e.getValue());
            assertFalse(e.getKey() + "=" + v, v.contains(SECRET));
            assertFalse(e.getKey() + "=" + v, v.contains("jdoe"));
        }
        for (String name : new String[]{"ldap.bind_dn", "db.type", "db.instance", "db.statement", "db.user",
            "peer.host", "peer.port"}) {
            assertFalse(name, attrs.containsKey(name));
        }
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
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,connect,,ldap.example.com]"));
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
    public void bindHasTheConnectedServerAndResultCodeButNoBindDn() {
        run("UNBOUNDID_BIND", null, "THIS", new FakeConnection(), "REQ", new FakeBindRequest(),
            "RET", new FakeBindResult(0));

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("bind", a.get("db.operation.name"));
        assertEquals("ldap.example.com", a.get("server.address"));
        assertEquals(1389, a.get("server.port"));
        assertEquals("0", a.get("db.response.status_code"));
        assertFalse(a.containsKey("error.type"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,bind]"));
        assertEquals(0L, fixture.zabbix("db.client.errors[ldap,,bind]"));
    }

    /** (b) UnboundID: result 49 is {@code invalid_credentials} with {@code db.response.status_code=49}. */
    @Test
    public void wrongPasswordIsInvalidCredentialsWithStatusCode49() {
        Map<String, Object> r = run("UNBOUNDID_BIND", new FakeLdapException(49), "THIS", new FakeConnection(),
            "REQ", new FakeBindRequest());

        assertEquals(LdapProbes.INVALID_CREDENTIALS, r.get(Spy.ERROR_TYPE));
        Map<String, Object> a = fixture.traceAttrs();
        assertEquals(LdapProbes.INVALID_CREDENTIALS, a.get("error.type"));
        assertEquals("49", a.get("db.response.status_code"));
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap,,bind]"));
    }

    @Test
    public void otherResultCodeIsTheExceptionClass() {
        Map<String, Object> r = run("UNBOUNDID_SEARCH", new FakeLdapException(32), "THIS", new FakeConnection(),
            "REQ", new FakeSearchRequest());

        assertEquals(FakeLdapException.class.getName(), r.get(Spy.ERROR_TYPE));
        assertEquals("32", fixture.traceAttrs().get("db.response.status_code"));
        assertEquals(1L, fixture.zabbix("db.client.errors[ldap,,search]"));
    }

    @Test
    public void searchHasBaseSanitisedFilterRowsAndStatus() {
        run("UNBOUNDID_SEARCH", null, "THIS", new FakeConnection(), "REQ", new FakeSearchRequest(),
            "RET", new FakeSearchResult());

        Map<String, Object> a = fixture.traceAttrs();
        assertEquals("ldap", a.get("db.system.name"));
        assertEquals("search", a.get("db.operation.name"));
        assertEquals("ou=people,dc=example,dc=com", a.get("ldap.base_dn"));
        assertEquals("(&(uid=?)(userPassword=?))", a.get("db.query.text"));
        assertEquals(3L, a.get("db.response.returned_rows"));
        assertEquals("0", a.get("db.response.status_code"));
        assertEquals("ldap.example.com", a.get("server.address"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search]"));
        assertEquals(1L, fixture.zabbix("db.client.calls[ldap,,search,,ldap.example.com]"));
    }

    @Test
    public void operationsShareTheMetricAndGroupWithTheJndiProbes() {
        run("UNBOUNDID_CONNECT", null, "HOST", "ldap.example.com", "PORT", 389);
        run("UNBOUNDID_BIND", null, "THIS", new FakeConnection(), "RET", new FakeBindResult(0));
        run("UNBOUNDID_SEARCH", null, "THIS", new FakeConnection(), "REQ", new FakeSearchRequest(),
            "RET", new FakeSearchResult());
        run("LDAP_SEARCH", null, "BASE", "dc=example,dc=com", "FILTER", "(cn=ann)");

        assertEquals(4L, fixture.zabbix("db.client.calls[ldap]"));
        assertEquals(2L, fixture.zabbix("db.client.calls[ldap,,search]"));
        assertEquals(4L, fixture.zabbix("db.client.calls[]"));
        for (String name : new String[]{"UNBOUNDID_CONNECT", "UNBOUNDID_BIND", "UNBOUNDID_SEARCH"}) {
            assertEquals(name, "ldap", fixture.sdefs().get(name).getGroup());
            assertEquals(name, "ldap", fixture.sdefs().get(name).getGuard());
        }
    }
}
