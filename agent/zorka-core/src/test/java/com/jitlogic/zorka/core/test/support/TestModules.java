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

package com.jitlogic.zorka.core.test.support;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;

/**
 * Default Module Catalog of {@link ZorkaFixture}: Module {@code test}, created by a Module Trigger when a class of
 * {@link #PROBE_PREFIX} loads.
 */
public final class TestModules {

    public static final String PROBE_PREFIX = "com.jitlogic.zorka.core.test.spy.probe";

    private TestModules() {
    }

    /** Does nothing; its creation is what tests look for. */
    public static class TestProbeModule extends AgentModule {
        public TestProbeModule(ModuleContext ctx) {
            super(ctx);
        }
    }

    public static final ModuleCatalog CATALOG = ModuleCatalog.of(
            entry("test", TestProbeModule.class.getName(), ctx -> new TestProbeModule(ctx), PROBE_PREFIX)
    );
}
