package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.*;

/** {@code http.server.instrument} and {@code http.client.instrument}: every Probe of the group, and its metrics. */
public class HttpGroupSwitchUnitTest {

    private static final String[] MODULES = {"http", "apache/catalina", "servers/jetty", "servers/undertow",
        "servers/grizzly", "libs/spring5", "http/spring-mvc", "apache/httpclient", "jvm", "http/spring-client",
        "http/jdk-client", "http/okhttp", "http/jetty-client"};
    private static final String[] SERVER_PROBES = {"SERVLET_HTTP", "CATALINA_HTTP", "JETTY_HTTP", "UNDERTOW_HTTP_2",
        "GRIZZLY_HTTP", "SPRING_MVC_HANDLER", "SPRING_MVC_EXCEPTION", "SPRING_MVC_RENDER"};
    private static final String[] CLIENT_PROBES = {"SPRING_WEB_HTTP_CLIENT",
        "SPRING_WEB_HTTP_INTERCEPT", "SPRING_WEB_HTTP_CHAIN_END",
        "APACHE_HTTPCLIENT3_EXECUTE",
        "APACHE_HTTPCLIENT_4_DO_EXECUTE", "APACHE_HTTPCLIENT_4_ATTEMPT", "APACHE_HTTPCLIENT_4_DIRECTOR_ATTEMPT",
        "APACHE_HTTPCLIENT_5_DO_EXECUTE",
        "APACHE_HTTPCLIENT_5_ATTEMPT", "APACHE_HTTPCLIENT_5_ASYNC_BEGIN", "APACHE_HTTPCLIENT_5_ASYNC_ATTEMPT",
        "APACHE_HTTPASYNCCLIENT_4_BEGIN", "APACHE_HTTPASYNCCLIENT_4_ATTEMPT", "APACHE_HTTPASYNCCLIENT_4_RESPONSE",
        "APACHE_HTTPCORE_5_FUTURE_COMPLETED", "APACHE_HTTPCORE_5_FUTURE_FAILED", "APACHE_HTTPCORE_5_FUTURE_CANCEL",
        "APACHE_HTTPCORE_4_FUTURE_COMPLETED", "APACHE_HTTPCORE_4_FUTURE_FAILED", "APACHE_HTTPCORE_4_FUTURE_CANCEL",
        "APACHE_HTTPCLIENT_4_POOL", "APACHE_HTTPCLIENT_5_POOL", "JDK_HUC_BEGIN", "JDK_HUC_INPUT", "JDK_HUC_REDIRECT", "JDK_HUC_DISCONNECT",
        "JDK_HTTP_CLIENT_SEND", "JDK_HTTP_CLIENT_BEGIN", "JDK_HTTP_CLIENT_INJECT", "JDK_HTTP_CLIENT_FILTERS",
        "JDK_HTTP_CLIENT_RESPONSE", "JDK_HTTP_CLIENT_FAIL", "OKHTTP_EXECUTE", "OKHTTP_ENQUEUE", "OKHTTP_RESPONSE",
        "OKHTTP_FAILURE", "OKHTTP_ATTEMPT", "OKHTTP_INJECT", "OKHTTP_POOL", "JETTY_CLIENT_SEND", "JETTY_CLIENT_SEND_ASYNC",
        "JETTY_CLIENT_11_COMPLETE", "JETTY_CLIENT_12_COMPLETE", "JETTY_CLIENT_POOL"};

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private void start(String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(true).modules(MODULES);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
    }

    private void assertProbes(String[] names, boolean present) {
        Set<String> sdefs = fixture.sdefs().keySet();
        for (String n : names) {
            assertEquals(n + " in " + sdefs, present, sdefs.contains(n));
        }
    }

    private void assertMetric(String name, String zabbixKey, boolean present) {
        assertEquals(name, present, fixture.agent().getMetricStore().find(name) != null);
        ZabbixKeyRegistry keys = fixture.agent().getZabbixKeyRegistry();
        assertEquals(zabbixKey, present, keys.lookup(zabbixKey) != null);
    }

    @Test
    public void bothGroupsAreOnByDefault() {
        start();
        assertProbes(SERVER_PROBES, true);
        assertProbes(CLIENT_PROBES, true);
        assertMetric("http.server.request.duration", "http.server.calls", true);
        assertMetric("http.server.active_requests", "http.server.active_requests.value", true);
        assertMetric("http.client.request.duration", "http.client.calls", true);
        assertMetric("http.client.connection.max", "http.client.pool.max", true);
    }

    @Test
    public void serverGroupOff() {
        start("http.server.instrument", "no");
        assertProbes(SERVER_PROBES, false);
        assertProbes(CLIENT_PROBES, true);
        assertMetric("http.server.request.duration", "http.server.calls", false);
        assertMetric("http.server.active_requests", "http.server.active_requests.value", false);
        assertMetric("http.client.request.duration", "http.client.calls", true);
    }

    @Test
    public void clientGroupOff() {
        start("http.client.instrument", "no");
        assertProbes(SERVER_PROBES, true);
        assertProbes(CLIENT_PROBES, false);
        assertMetric("http.server.request.duration", "http.server.calls", true);
        assertMetric("http.client.request.duration", "http.client.calls", false);
        assertMetric("http.client.connection.max", "http.client.pool.max", false);
    }
}
