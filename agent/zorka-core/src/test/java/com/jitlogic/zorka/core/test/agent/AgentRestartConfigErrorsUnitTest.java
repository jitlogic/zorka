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

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.core.test.support.TestModules;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Collections;
import java.util.List;
import java.util.Properties;

import static org.junit.Assert.assertEquals;

/**
 * {@code AgentInstance.restart()} clears {@code ConfigErrors} before it reads the configuration, so a reload
 * counts the errors of the configuration it reads (as a start does) and none of the previous one.
 */
public class AgentRestartConfigErrorsUnitTest extends ZorkaFixture {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private AgentInstance agent;

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(TestModules.CATALOG);
    }

    @After
    public void tearDown() {
        if (agent != null) {
            agent.shutdown();
        }
    }

    private void start(String... kv) throws Exception {
        Properties props = new Properties();
        props.putAll(configProperties);
        props.setProperty("zorka.home.dir", tmp.getRoot().getPath());
        props.setProperty("zabbix", "no");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            props.setProperty(kv[i], kv[i + 1]);
        }
        agent = new AgentInstance(new AgentConfig(props), new TestSpyRetransformer(), catalogs());
        agent.start();
    }

    private long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    @Test
    public void errorCountedWhileConfigurationIsReloadedStaysCounted() throws Exception {
        long before = configErrors();
        // read by start() only: counts at start, and not at the reload
        start("zorka.diagnostics", "maybe");
        assertEquals("error at start", 1, configErrors() - before);

        agent.getConfig().setCfg("zorka.diagnostics", "yes");
        // read by config.initLoggers() at each start and reload
        agent.getConfig().setCfg("zorka.log.fsync", "maybe");
        agent.restart();

        assertEquals("only the error of the reloaded configuration", 1, configErrors());
    }

    @Test
    public void errorOfZabbixSettingsReadOnReloadStaysCounted() throws Exception {
        start();
        agent.getConfig().setCfg("zabbix.active", "maybe");
        agent.restart();

        assertEquals(1, configErrors());
    }
}
