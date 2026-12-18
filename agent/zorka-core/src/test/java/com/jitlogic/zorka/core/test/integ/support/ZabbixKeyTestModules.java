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

package com.jitlogic.zorka.core.test.integ.support;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ZabbixKey;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/** Test Modules with Zabbix Keys. */
public class ZabbixKeyTestModules {

    public static class KeyModule extends AgentModule {
        public KeyModule(ModuleContext ctx) {
            super(ctx);
        }

        @ZabbixKey("km.hello")
        public String hello(String who) {
            return "hello " + who;
        }
    }

    public static class LazyModule extends AgentModule {
        public LazyModule(ModuleContext ctx) {
            super(ctx);
        }

        @ZabbixKey("lazy.key")
        public String key() {
            return "lazy";
        }
    }

    public static final ModuleCatalog CATALOG = ModuleCatalog.of(
            entry("keymod", KeyModule.class.getName(), ctx -> new KeyModule(ctx)),
            entry("lazy", LazyModule.class.getName(), ctx -> new LazyModule(ctx))
    );
}
