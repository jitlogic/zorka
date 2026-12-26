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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.tracedata.MetricsRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.common.util.ZorkaConfigException;
import com.jitlogic.zorka.common.util.ZorkaRuntimeException;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.LegacyConfig;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionManager;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveRequest;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.StateGaugeSet;
import com.jitlogic.zorka.core.metrics.StoredCounter;
import com.jitlogic.zorka.core.mod.AgentConfigView;
import com.jitlogic.zorka.core.spy.ltracer.LTracerLib;
import com.jitlogic.zorka.core.spy.output.HttpTraceTransport;
import com.jitlogic.zorka.core.spy.output.LTraceOutput;
import com.jitlogic.zorka.core.spy.output.ZicoOutput;
import com.jitlogic.zorka.core.spy.stracer.STracerLib;
import com.jitlogic.zorka.core.test.ext.support.TestExtJar;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.core.test.support.TestModules;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.io.File;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import static org.junit.Assert.*;

/** Messages that name a configuration key show the name the user wrote, when the configuration was given names. */
public class ConfigNamesUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;
    private long configErrors0;

    @Before
    public void setUp() {
        trapper = new MemoryTrapper();
        // Not a MemoryTrapper itself: initLoggers() replaces that one when no log output is on.
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper::trap);
        trapper.drain();
        configErrors0 = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    @After
    public void tearDown() {
        trapper.drain();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - configErrors0;
    }

    /** @return warnings and errors logged so far; forgets them */
    private List<String> messages() {
        List<String> rslt = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.drain()) {
            if (m.getLogLevel() == ZorkaLogLevel.WARN || m.getLogLevel() == ZorkaLogLevel.ERROR) {
                rslt.add(m.getMsg());
            }
        }
        return rslt;
    }

    private static Properties badValues() {
        Properties props = new Properties();
        props.setProperty("test.int", "one");
        props.setProperty("test.long", "two");
        props.setProperty("test.kilo", "3x");
        props.setProperty("test.bool", "maybe");
        props.setProperty("test.old", "yes");
        return props;
    }

    private static void readBadValues(AgentConfig config) {
        assertEquals((Integer) 1, config.intCfg("test.int", 1));
        assertEquals((Long) 2L, config.longCfg("test.long", 2L));
        assertEquals((Long) 3L, config.kiloCfg("test.kilo", 3L));
        assertEquals(Boolean.TRUE, config.boolCfg("test.bool", true));
        new AgentConfigView(config).obsolete("test.old", "use test.new");
    }

    @Test
    public void textsWithoutNames() {
        Properties props = badValues();
        props.setProperty("zorka.home.dir", "/nonexistent");

        readBadValues(new AgentConfig(props));

        assertEquals(Arrays.asList(
                "Cannot parse key 'test.int' -> 'one'. Returning default value of 1.",
                "Cannot parse key 'test.long' -> 'two'. Returning default value of 2.",
                "Cannot parse key 'test.kilo' -> '3x'. Returning default value of 3.",
                "Invalid value for 'test.bool' -> 'maybe'. Setting default value of 'true",
                "Configuration key 'test.old' is obsolete and ignored: use test.new"), messages());
        assertEquals(4, configErrors());
    }

    /** A name that does not hold the Agent key: {@code tracer.net.http.qlen} shows as {@code <tracer_net_http_qlen>}. */
    private static String name(String key) {
        return "<" + key.replace('.', '_') + ">";
    }

    private static AgentConfig named(String... kv) {
        Properties props = new Properties();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            props.setProperty(kv[i], kv[i + 1]);
        }
        return new AgentConfig(Collections.singletonList(ConfigLayer.of(props)), ConfigNamesUnitTest::name);
    }

    @Test
    public void nameOfGivesTheKeyWithoutNames() {
        AgentConfig unnamed = new AgentConfig(new Properties() {{
            setProperty("zorka.home.dir", "/nonexistent");
        }});
        assertEquals("tracer.type", unnamed.nameOf("tracer.type"));
        assertEquals("http.tls", unnamed.nameOf("zorka.http.tls", "http.tls"));
        assertEquals("<zorka_http_tls>", named().nameOf("zorka.http.tls", "http.tls"));
    }

    @Test
    public void typedGettersAndObsoleteShowNames() {
        readBadValues(new AgentConfig(Collections.singletonList(ConfigLayer.of(badValues())),
                ConfigNamesUnitTest::name));

        assertEquals(Arrays.asList(
                "Cannot parse key '<test_int>' -> 'one'. Returning default value of 1.",
                "Cannot parse key '<test_long>' -> 'two'. Returning default value of 2.",
                "Cannot parse key '<test_kilo>' -> '3x'. Returning default value of 3.",
                "Invalid value for '<test_bool>' -> 'maybe'. Setting default value of 'true",
                "Configuration key '<test_old>' is obsolete and ignored: use test.new"), messages());
    }

    @Test
    public void legacyConfigShowsNames() {
        LegacyConfig.warn(named("scripts", "init.bsh", "scripts.auto", "yes", "auto.com.example", "other.bsh",
                "zorka.scripts.dir", "/nonexistent", "zorka.https", "yes", "zorka.https.port", "8643"));

        assertEquals(Arrays.asList(
                "Configuration key '<scripts>' is ignored: BeanShell scripts are no longer supported, use '<modules>'.",
                "Configuration key '<scripts_auto>' is ignored, use '<modules_auto>'.",
                "Rule '<auto_com_example> = other.bsh' is ignored: BeanShell scripts are no longer supported, name a "
                        + "module id.",
                "Configuration key '<zorka_scripts_dir>' is ignored: BeanShell scripts are no longer supported.",
                "Configuration of the removed HTTPS server is ignored ('<zorka_https>', '<zorka_https_port>'): for "
                        + "TLS on the built-in HTTP server set '<zorka_http> = yes' and '<zorka_http_tls> = yes' with "
                        + "'<zorka_http_keystore>' and '<zorka_http_keystore_pass>'."), messages());
    }

    @Test
    public void missingDirIsReportedOncePerKeyAndCounted() {
        AgentConfig config = named();

        config.missingDir("spy.dump", "spy.dump.dir");
        config.missingDir("jvm.thread.dumper", "jvm.thread.dumper.log.path", "zorka.log.dir");
        config.missingDir("spy.dump", "spy.dump.dir");

        assertEquals(Arrays.asList(
                "<spy_dump> has no effect: there is no home directory. Set <spy_dump_dir>.",
                "<jvm_thread_dumper> has no effect: there is no home directory. Set <jvm_thread_dumper_log_path> or "
                        + "<zorka_log_dir>."), messages());
        assertEquals(2, configErrors());

        named().missingDir("spy.dump", "spy.dump.dir"); // another configuration object
        assertEquals(1, messages().size());
    }

    private static String tlsError(AgentConfig config) {
        AgentInstance agent = new AgentInstance(config, new TestSpyRetransformer());
        try {
            agent.getHttpService();
            return null;
        } catch (ZorkaConfigException e) {
            return e.getMessage();
        }
    }

    @Test
    public void httpServiceNamesTheTlsSetting() {
        Properties props = new Properties();
        props.setProperty("zorka.home.dir", "/nonexistent");
        props.setProperty("zorka.http", "yes");
        props.setProperty("zorka.http.tls", "maybe");

        assertEquals("http.tls should be set to either 'yes' or 'no' (val=null)", tlsError(new AgentConfig(props)));
        assertEquals("<zorka_http_tls> should be set to either 'yes' or 'no' (val=null)",
                tlsError(named("zorka.http", "yes", "zorka.http.tls", "maybe")));
    }

    @Test
    public void moduleSettingsAreNamed() throws Exception {
        AgentInstance agent = new AgentInstance(named("zabbix", "no", "zorka.log.file", "no", "tracer.tuner", "no",
                "zorka.diagnostics", "no", "modules", "nope", "auto.com.example", "nope2"),
                new TestSpyRetransformer(), Collections.singletonList(TestModules.CATALOG));
        try {
            agent.start();
            assertEquals(Arrays.asList(
                    "Invalid module trigger rule '<auto_com_example> = nope2': unknown module or empty prefix.",
                    "Unknown module in '<modules>': nope"), messages());
        } finally {
            agent.shutdown();
        }
    }

    @Test
    public void extensionSettingsAreNamed() throws Exception {
        File dir = tmp.newFolder("ext");
        TestExtJar.extension(dir, "ok.jar", "okext", "ok", "OkCatalog");
        AgentConfig config = named("zorka.ext.dir", dir.getPath(), "extensions", "att", "ext.ok.policy", "loose",
                "ext.error.limit", "1");
        ExtensionManager extensions = new ExtensionManager(config);
        Extension attached = extensions.attach("att", "1", TestModules.CATALOG);

        extensions.start();
        assertEquals(Collections.singletonList(
                "Extension att is attached: its listing in '<extensions>' is ignored."), messages());

        config.setCfg("extensions", "ok");
        extensions.reload();
        assertEquals(Collections.singletonList("Invalid '<ext_ok_policy>' value 'loose': using strict."), messages());

        config.setCfg("extensions", "");
        extensions.reload();
        assertEquals("not in <extensions>", extensions.extension("ok").reason());
        trapper.drain();

        attached.error(new RuntimeException("boom"));
        assertEquals(Collections.singletonList("Extension att tripped after 1 errors (<ext_error_limit> = 1); "
                + "last error: java.lang.RuntimeException: boom"), messages());
    }

    @Test
    public void zabbixActiveSettingsAreNamed() {
        new ZabbixActiveAgent(named("zabbix.server.addr", "127.0.0.1", "zabbix.server.port", "abc"), null, null);

        assertEquals(Collections.singletonList("Cannot use <zabbix_server_addr> = '127.0.0.1': <zabbix_server_port> "
                + "= 'abc' is not a number. No server to talk to"), messages());

        try {
            new ZabbixActiveAgent(named("zabbix.active.host_metadata", "x"), null, null);
            fail("no exception");
        } catch (ZorkaRuntimeException e) {
            assertEquals("Config key <zabbix_active_host_metadata> is not supported anymore.  Use "
                    + "<zabbix_active_metadata> instead.", e.getMessage());
        }
    }

    @Test
    public void overlongActiveCheckAnswerNamesTheSetting() throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        try (ServerSocket server = new ServerSocket(0, 1, loopback);
             Socket client = new Socket(loopback, server.getLocalPort())) {
            server.accept().close();
            assertNull(new ZabbixActiveRequest(client, named()).getActiveResponse());
        }

        assertEquals(Collections.singletonList(
                "Active check response is incomplete or longer than <zabbix_active_message_size>"), messages());
    }

    @Test
    public void tracerMessagesShowNames() {
        AgentConfig config = named();

        new STracerLib(new SymbolRegistry(), new MetricsRegistry(), null, config, new MethodCallStatistics())
                .resumeContext("key", "type", "attr", false);
        new LTraceOutput(config, ZorkaUtil.map("http.qlen", "many"), new SymbolRegistry(),
                new HttpTraceTransport(request -> null));

        List<String> messages = messages();
        assertEquals(2, messages.size());
        assertEquals("Async Spans and context hand-off need the local tracer (<tracer_type> = local); with the "
                + "streaming tracer they do nothing.", messages.get(0));
        assertEquals("Invalid <tracer_net_http_qlen> = 'many': using the default " + ZicoOutput.DEFAULT_QLEN,
                messages.get(1));
    }

    /** Declares metrics with an interval of 0, then goes past the series cap of 1 in a metric and in a gauge set. */
    private List<String> metricMessages(AgentConfig config) {
        config.setCfg("metrics.interval", "0");
        config.setCfg("metrics.series.max", "1");
        MetricStore store = new AgentInstance(config, new TestSpyRetransformer()).getMetricStore();
        StoredCounter counter = (StoredCounter) store.declare(
                new MetricDefinition(MetricKind.COUNTER, "t.count", "1", null, "route"), null);
        StateGaugeSet set = new StateGaugeSet(store, null, null, "t.name", null, "test", DynImpl.instance(), null);
        try {
            counter.add(1, "/a");
            counter.add(1, "/b");

            set.gauge("t.level", "1", null, "level");
            set.track("one", "one");
            set.track("two", "two");
            set.collect();
        } finally {
            set.close();
            store.release(counter); // the last metric: the collector is no longer scheduled
        }
        return messages();
    }

    @Test
    public void metricSettingsAreNamed() {
        Properties props = new Properties();
        props.setProperty("zorka.home.dir", "/nonexistent");

        assertEquals(Arrays.asList(
                "Invalid metrics.interval = 0, using 10000 ms.",
                "Metric 't.count' reached 1 series (metrics.series.max): further label combinations are counted in "
                        + "one series labelled otel.metric.overflow=true.",
                "Gauge set t.name of test: more objects queued in one interval than its bound (metrics.series.max = 1)"
                        + ": further objects are not tracked (counted in StateDropped)."),
                metricMessages(new AgentConfig(props)));
        assertEquals(Arrays.asList(
                "Invalid <metrics_interval> = 0, using 10000 ms.",
                "Metric 't.count' reached 1 series (<metrics_series_max>): further label combinations are counted in "
                        + "one series labelled otel.metric.overflow=true.",
                "Gauge set t.name of test: more objects queued in one interval than its bound (<metrics_series_max> "
                        + "= 1): further objects are not tracked (counted in StateDropped)."),
                metricMessages(named()));
    }

    private static String zabbixTraceOutputError(AgentConfig config) throws Exception {
        try {
            new LTracerLib(new SymbolRegistry(), new MetricsRegistry(), null, config, new MethodCallStatistics())
                    .toZabbix("127.0.0.1", 1, "test", 0, 65536, 1, 10, 2, 1000, 0);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    @Test
    public void zabbixTraceOutputNamesItsQueueLength() throws Exception {
        Properties props = new Properties();
        props.setProperty("zorka.home.dir", "/nonexistent");

        assertEquals("tracer.net.qlen must be at least 1 for the Zabbix trace output, got 0",
                zabbixTraceOutputError(new AgentConfig(props)));
        assertEquals("<tracer_net_qlen> must be at least 1 for the Zabbix trace output, got 0",
                zabbixTraceOutputError(named()));
    }
}
