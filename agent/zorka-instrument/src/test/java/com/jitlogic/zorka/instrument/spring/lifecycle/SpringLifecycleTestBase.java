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

import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.After;

import java.util.ArrayList;
import java.util.List;

/**
 * Base of the tests of {@code spring/lifecycle}: the agent with the Module and the Prometheus output, the fakes of
 * Boot and the application loaded through the agent's transformer.
 */
public abstract class SpringLifecycleTestBase {

    static final String APP = "com.example.lifecycleapp.LifecycleScenarios";

    private static final String[] PREFIXES = {"org.springframework.boot.", "org.springframework.context.",
        "com.example.lifecycleapp."};

    protected final GaugeScrape scrape = new GaugeScrape();
    protected InstrumentFixture f;
    protected TransformingLoader app;

    protected void start(String... props) {
        start(true, props);
    }

    protected void start(boolean tracer, String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(tracer)
            .modules("spring/lifecycle", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
        MainSubmitter.setTracer(f.agent().getTracer());
        MainSubmitter.setSubmitter(f.agent().getSubmitter());
        app = new TransformingLoader(f.agent(), PREFIXES);
    }

    @After
    public void stopAgent() throws Exception {
        MainSubmitter.setSubmitter(null);
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    protected Object call(String method, Object... args) {
        return app.call(APP, method, args);
    }

    /** @return the sample lines of a metric after a collection cycle */
    protected List<String> series(String name) {
        List<String> ret = new ArrayList<String>();
        for (String line : scrape.collected()) {
            if (line.startsWith(name + "{") || line.startsWith(name + " ")) {
                ret.add(line);
            }
        }
        return ret;
    }

    /** @return the value of the one series of a metric with these labels; null without one */
    protected Double value(String name, String... labels) {
        List<String> found = series(name);
        for (String label : labels) {
            found = GaugeScrape.containing(found, label);
        }
        if (found.size() > 1) {
            throw new AssertionError("more than one series: " + found);
        }
        return found.isEmpty() ? null : Double.valueOf(found.get(0).substring(found.get(0).lastIndexOf(' ') + 1));
    }
}
