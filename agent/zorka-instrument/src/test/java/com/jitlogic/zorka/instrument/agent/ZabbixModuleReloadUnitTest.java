package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * A reload starts the Zabbix services only through the Zabbix Module, once, and reads their settings once, as a
 * start does. Errors of Zabbix settings are counted in {@code CONFIG_ERRORS}; {@code restart()} clears the counter
 * first, so its absolute value is compared with {@link InstrumentFixture#configErrors()} after the start.
 */
public class ZabbixModuleReloadUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private static long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    private static boolean connects(int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), timeoutMs);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @Test(timeout = 30000)
    public void passiveSettingErrorCountsTheSameAfterRestartAsAfterStart() throws Exception {
        int port = AgentModulesLifecycleUnitTest.freePort();
        fixture = InstrumentFixture.builder().modules("zabbix")
            .prop("zabbix", "yes")
            .prop("zabbix.listen.addr", "127.0.0.1")
            .prop("zabbix.listen.port", String.valueOf(port))
            .prop("zabbix.tls", "maybe")
            .start();
        assertEquals("errors after start", 1, fixture.configErrors());

        fixture.agent().restart();

        assertEquals("errors after restart", 1, configErrors());
        assertTrue("listener restarted by the Module", connects(port, 2000));
    }

    @Test(timeout = 30000)
    public void restartOpensNoListenerWhenNoModuleRequiresZabbix() throws Exception {
        int port = AgentModulesLifecycleUnitTest.freePort();
        fixture = InstrumentFixture.builder()
            .prop("zabbix", "yes")
            .prop("zabbix.listen.addr", "127.0.0.1")
            .prop("zabbix.listen.port", String.valueOf(port))
            .start();

        fixture.agent().restart();

        if (connects(port, 1000)) {
            fail("restart() opened the Zabbix listener without the Zabbix Module");
        }
    }

    @Test(timeout = 30000)
    public void activeAgentFirstTurnedOnByRestartIsSetUpOnce() throws Exception {
        fixture = InstrumentFixture.builder().modules("zabbix")
            .prop("zabbix", "no")
            .prop("zabbix.active", "no")
            .prop("zabbix.active.server.addr", "127.0.0.1:" + AgentModulesLifecycleUnitTest.freePort())
            .start();
        fixture.agent().getConfig().setCfg("zabbix.active", "yes");
        fixture.agent().getConfig().setCfg("zabbix.active.check.interval", "maybe");

        fixture.agent().restart();

        assertEquals("errors after restart", 1, configErrors());
    }

    @Test(timeout = 30000)
    public void activeAgentReadsItsSettingsAgainOnRestart() throws Exception {
        fixture = InstrumentFixture.builder().modules("zabbix")
            .prop("zabbix", "no")
            .prop("zabbix.active", "yes")
            .prop("zabbix.active.server.addr", "127.0.0.1:" + AgentModulesLifecycleUnitTest.freePort())
            .prop("zabbix.active.check.interval", "maybe")
            .start();
        assertEquals("errors after start", 1, fixture.configErrors());

        fixture.agent().restart();

        assertEquals("errors after restart", 1, configErrors());
    }
}
