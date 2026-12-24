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
import com.jitlogic.zorka.instrument.annotations.AnnotationsModule;

/**
 * The agent's base setup (Module {@code init}): Zabbix when {@code zabbix} (default yes) or
 * {@code zabbix.active} is on, the tracer when {@code tracer} is on, metrics when any metrics output is on, the
 * annotations of applications unless {@code annotations.instrument} is off, and always JVM monitoring.
 */
public class InitModule extends AgentModule {

    public InitModule(ModuleContext ctx) {
        super(ctx);
        ModuleConfig cfg = ctx.config();

        if (cfg.bool("zabbix", true) || cfg.bool("zabbix.active", false)) {
            ctx.require(ZabbixModule.class);
        }

        if (cfg.bool("tracer", false)) {
            ctx.require(TracerModule.class);
        }

        if (cfg.bool("influxdb", false) || cfg.bool("opentsdb", false) || cfg.bool("graphite", false)
            || cfg.bool("prometheus", false) || cfg.bool("prometheus.push", false)) {
            ctx.require(MetricsModule.class);
        }

        if (cfg.bool("annotations.instrument", true)) {
            ctx.require(AnnotationsModule.class); // no Module Trigger: annotation classes are never loaded
        }

        ctx.require(JvmModule.class);
    }
}
