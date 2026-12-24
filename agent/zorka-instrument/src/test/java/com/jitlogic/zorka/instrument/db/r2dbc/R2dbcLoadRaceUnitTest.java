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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;

/** {@code R2dbcEntityTemplate} defined by an application thread while {@code db/r2dbc} registers its Probes. */
public class R2dbcLoadRaceUnitTest {

    private static final String TEMPLATE = "org.springframework.data.r2dbc.core.R2dbcEntityTemplate";

    private static final List<String> TEMPLATE_PROBES =
        Arrays.asList("R2DBC_TEMPLATE", "R2DBC_TEMPLATE_UPDATE", "R2DBC_TEMPLATE_ENTITY");

    private final List<Object> defined = Collections.synchronizedList(new ArrayList<Object>());

    /** @return names of the definitions that have a context in the class */
    private static Set<String> probes(InstrumentFixture f, String className) {
        Set<String> ret = new HashSet<String>();
        for (int id = 1; id < 1000; id++) {
            SpyContext ctx = f.agent().getClassTransformer().getContext(id);
            if (ctx != null && className.equals(ctx.getClassName())) {
                ret.add(ctx.getSpyDefinition().getName());
            }
        }
        return ret;
    }

    @Test
    public void aTemplateDefinedDuringTheModuleStartGetsItsProbes() throws Exception {
        FakeInstrumentation jvm = new FakeInstrumentation();
        try (InstrumentFixture f = InstrumentFixture.builder().tracer(true).instrumentation(jvm.instrumentation)
                .start()) {
            jvm.transformer = f.agent().getClassTransformer();
            TransformingLoader app = new TransformingLoader(f.agent(), "org.springframework.data.");
            // the scan of the first registration: the Probes of the template are not there yet
            jvm.onNextScan = () -> {
                Thread t = new Thread(() -> {
                    try {
                        defined.add(app.loadClass(TEMPLATE));
                    } catch (ClassNotFoundException e) {
                        defined.add(e);
                    }
                });
                t.start();
                try {
                    t.join(10000);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            };

            f.agent().getModuleManager().registry().create("db/r2dbc");
            assertEquals(defined.toString(), 1, defined.size());
            assertEquals(Collections.emptySet(), probes(f, TEMPLATE));
            jvm.loaded.add((Class<?>) defined.get(0)); // the define ends only now, after the start

            assertEquals(TEMPLATE, jvm.retransformed.poll(10, TimeUnit.SECONDS));
            assertEquals(new HashSet<String>(TEMPLATE_PROBES), probes(f, TEMPLATE));
        }
    }
}
