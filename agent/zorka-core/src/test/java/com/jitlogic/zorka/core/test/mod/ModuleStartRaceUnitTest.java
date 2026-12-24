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

package com.jitlogic.zorka.core.test.mod;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture.TCLASS1;
import static com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture.TCLASS2;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static org.junit.Assert.*;

/**
 * Classes that another thread defines while a Module starts: the JVM lists them as loaded only once the define has
 * ended, so the retransforms of the Module's registrations miss them.
 */
public class ModuleStartRaceUnitTest extends ZorkaFixture {

    /** Registers definition {@code a}, waits for another thread, registers {@code b}. */
    public static class RacingModule extends AgentModule {

        public RacingModule(ModuleContext ctx, Runnable meanwhile) {
            super(ctx);
            probe(ctx.spy(), "a");
            Thread t = new Thread(meanwhile);
            t.start();
            try {
                t.join(10000);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            probe(ctx.spy(), "b");
        }

        private static void probe(Spy spy, String name) {
            SpyProcessor proc = rec -> rec;
            spy.add(spy.instrument(name).include(spy.byMethod(TCLASS1, "trivialMethod")).onEnter(proc));
        }
    }

    private final FakeInstrumentation jvm = new FakeInstrumentation();
    private final List<Class<?>> defined = new ArrayList<Class<?>>();
    private AgentInstance agent;

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(ModuleCatalog.of(ModuleCatalog.entry("race", RacingModule.class.getName(),
            ctx -> new RacingModule(ctx, this::defineClasses))));
    }

    @Before
    public void startAgent() {
        Properties props = new Properties();
        props.putAll(configProperties);
        AgentConfig config = new AgentConfig(props);
        agent = new AgentInstance(config, new RealSpyRetransformer(jvm.instrumentation, config), catalogs());
        agent.start();
        jvm.transformer = agent.getClassTransformer();
    }

    @After
    public void stopAgent() {
        agent.shutdown();
    }

    /** Transforms and defines a class that no definition matches, then one that they match. */
    private void defineClasses() {
        try {
            defined.add(instantiate(agent.getClassTransformer(), TCLASS2).getClass());
            defined.add(instantiate(agent.getClassTransformer(), TCLASS1).getClass());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** @return names of the definitions that have a context in the class */
    private Set<String> probes(String className) {
        Set<String> ret = new HashSet<String>();
        for (int id = 1; id < 100; id++) {
            SpyContext ctx = agent.getClassTransformer().getContext(id);
            if (ctx != null && className.equals(ctx.getClassName())) {
                ret.add(ctx.getSpyDefinition().getName());
            }
        }
        return ret;
    }

    @Test
    public void aClassDefinedDuringAModuleStartGetsTheLaterDefinitionsOnceItIsLoaded() throws Exception {
        agent.getModuleManager().registry().create("race");
        assertEquals(2, defined.size());
        assertEquals(Collections.singleton("a"), probes(TCLASS1));

        jvm.loaded.addAll(defined); // the defines end only now, after the start

        assertEquals(TCLASS1, jvm.retransformed.poll(10, TimeUnit.SECONDS));
        assertEquals(new HashSet<String>(Arrays.asList("a", "b")), probes(TCLASS1));
        assertNull("nothing else is retransformed", jvm.retransformed.poll(500, TimeUnit.MILLISECONDS));
    }
}
