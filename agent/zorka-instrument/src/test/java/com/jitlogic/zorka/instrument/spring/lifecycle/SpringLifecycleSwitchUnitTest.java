/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.spring.lifecycle;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import java.time.Duration;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@code spring.lifecycle.instrument=no}. */
public class SpringLifecycleSwitchUnitTest extends SpringLifecycleTestBase {

    @Test
    public void withTheGroupOffNothingIsRegisteredDeclaredOrShown() {
        start("spring.lifecycle.instrument", "no");
        call("run", Duration.ofSeconds(2), Duration.ofSeconds(3));
        call("publish", "readiness", "REFUSING_TRAFFIC");
        call("check", call("indicator", "plain"), null);

        assertTrue(f.sdefs().keySet().toString(), f.sdefs().isEmpty());
        for (String line : scrape.collected()) {
            assertFalse(line, line.startsWith("spring_"));
        }
        for (String key : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(key, key.startsWith("spring."));
        }
        ModuleCatalog.Entry entry = BuiltinModules.catalog().entries().stream()
            .filter(e -> e.id().equals("spring/lifecycle")).findFirst().get();
        for (String line : ModuleSnapshot.lines(f, entry)) {
            assertFalse(line, line.startsWith("sdef ") || line.startsWith("metric ") && line.contains(" spring."));
        }
    }
}
