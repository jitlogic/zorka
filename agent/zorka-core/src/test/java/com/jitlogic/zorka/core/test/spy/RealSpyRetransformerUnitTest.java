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

package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.test.spy.support.FakeInstrumentation;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class RealSpyRetransformerUnitTest extends ZorkaFixture {

    private final FakeInstrumentation jvm = new FakeInstrumentation();
    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;

    @Before
    public void swapTrapper() {
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // takes over what the replaced one held
    }

    @After
    public void restoreTrapper() {
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private List<Throwable> errors() {
        List<Throwable> ret = new ArrayList<Throwable>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == ZorkaLogLevel.ERROR && "RealSpyRetransformer".equals(m.getTag())) {
                ret.add(m.getE());
            }
        }
        return ret;
    }

    private Set<String> ownName() {
        return new HashSet<String>(Collections.singleton(getClass().getName()));
    }

    @Test
    public void anErrorOfAScanIsLoggedAndALaterRetransformStillRuns() throws Exception {
        jvm.transformer = spyTransformer;
        jvm.loaded.add(getClass());
        RealSpyRetransformer retransformer = new RealSpyRetransformer(jvm.instrumentation, config);
        Error failure = new NoClassDefFoundError("thrown while scanning");

        retransformer.retransformWhenLoaded(ownName(), c -> {
            throw failure;
        });
        retransformer.retransformWhenLoaded(ownName(), c -> true);

        assertEquals(getClass().getName(), jvm.retransformed.poll(10, TimeUnit.SECONDS));
        assertEquals(Collections.singletonList(failure), errors());
    }

    @Test
    public void anErrorOfABackgroundTaskIsLoggedAndTheNextTaskStillRuns() throws Exception {
        RealSpyRetransformer retransformer = new RealSpyRetransformer(jvm.instrumentation, config);
        Error failure = new NoClassDefFoundError("thrown by the task");
        BlockingQueue<String> threads = new LinkedBlockingQueue<String>();

        retransformer.runInBackground(() -> {
            threads.add(Thread.currentThread().getName());
            throw failure;
        });
        retransformer.runInBackground(() -> threads.add(Thread.currentThread().getName()));

        String first = threads.poll(10, TimeUnit.SECONDS);
        assertTrue(first, first != null && first.startsWith("ZORKA-retransform"));
        assertEquals("the same thread", first, threads.poll(10, TimeUnit.SECONDS));
        assertEquals(Collections.singletonList(failure), errors());
    }
}
