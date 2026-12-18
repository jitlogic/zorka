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

package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.ZorkaLib;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixActiveAgent;
import com.jitlogic.zorka.core.integ.TcpService;

/**
 * Zabbix agent (was {@code zabbix.bsh}): starts the passive listener ({@code zabbix}, default yes) and the active
 * agent ({@code zabbix.active}, default no), stops them with the Module, and answers the {@code agent.*} keys of
 * the Zabbix agent templates.
 */
public class ZabbixModule extends AgentModule {

    private final ZorkaLib zorkaLib;

    public ZabbixModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();
        AgentInstance agent = AgentModules.agent(ctx);
        zorkaLib = agent.getZorkaLib();

        if (cfg.bool("zabbix", true)) {
            ctx.log().info("Enabling ZABBIX Agent subsystem ...");
            final TcpService passive = agent.getZabbixAgentService();
            passive.restart();
            ctx.onStop(() -> passive.shutdown());
        }

        if (cfg.bool("zabbix.active", false)) {
            ctx.log().info("Enabling ZABBIX Active Agent subsystem ...");
            final ZabbixActiveAgent active = agent.getZabbixActiveAgent();
            active.start();
            ctx.onStop(() -> active.shutdown());
        }
    }

    /**
     * Tags the Zabbix active agent metadata ({@code zabbix.active.metadata}) when {@code zabbix.active} is on; the
     * Zabbix Module is required then. Does nothing otherwise.
     *
     * @param ctx context of the calling Module
     * @param tag tag, for example {@code JVM}
     */
    public static void tagMetadata(ModuleContext ctx, String tag) {
        if (ctx.config().bool("zabbix.active", false)) {
            ctx.require(ZabbixModule.class);
            AgentModules.agent(ctx).getZabbixLib().tagMetadata(tag);
        }
    }

    /** @return always 1 */
    @ZabbixKey("agent.ping")
    public int ping() {
        return 1;
    }

    /** @return agent version */
    @ZabbixKey("agent.version")
    public String version() {
        return zorkaLib.version();
    }

    /** @return the host name the agent presents ({@code zorka.hostname}), not the OS host name */
    @ZabbixKey("agent.hostname")
    public String hostname() {
        return zorkaLib.getHostname();
    }
}
