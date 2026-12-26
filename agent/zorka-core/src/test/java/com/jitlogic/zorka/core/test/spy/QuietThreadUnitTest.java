/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.MainSubmitter;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static com.jitlogic.zorka.core.spy.SpyLib.ON_ENTER;
import static com.jitlogic.zorka.core.spy.SpyLib.SF_IMMEDIATE;
import static org.junit.Assert.*;

/** The two flags that make a thread quiet while the Agent calls the application, each set and restored by its caller. */
public class QuietThreadUnitTest extends ZorkaFixture {

    private final List<Integer> submitted = new ArrayList<Integer>();

    public QuietThreadUnitTest() {
        configProperties.setProperty("tracer", "yes");
    }

    @Before
    public void countSubmissions() {
        MainSubmitter.setSubmitter((stage, id, flags, vals) -> submitted.add(id));
    }

    @After
    public void resetTheThread() {
        MainSubmitter.setInSubmit(false);
    }

    private static void submit(int id) {
        MainSubmitter.submit(ON_ENTER, id, SF_IMMEDIATE, new Object[0]);
    }

    @Test
    public void insideASubmissionNothingIsSubmitted() {
        assertFalse(MainSubmitter.setInSubmit(true));
        submit(1);
        assertTrue("a submission that was ignored leaves the flag", MainSubmitter.setInSubmit(false));
        submit(2);

        assertEquals(List.of(2), submitted);
        assertFalse(MainSubmitter.setInSubmit(false));
    }

    @Test
    public void theFlagOfASubmissionInProgressIsSeen() {
        List<Boolean> seen = new ArrayList<Boolean>();
        MainSubmitter.setSubmitter((stage, id, flags, vals) -> seen.add(MainSubmitter.setInSubmit(true)));

        submit(1);

        assertEquals(List.of(true), seen);
    }

    @Test
    public void aDisabledHandlerRecordsNothingAndKeepsWhatIsOpen() {
        LTraceHandler handler = ((LTracer) agentInstance.getTracer()).getLtHandler();
        MainSubmitter.traceEnter(42);
        tracer.traceBegin("HTTP", 0);
        TraceRecord open = handler.realTop();

        assertFalse(handler.setDisabled(true));
        MainSubmitter.traceEnter(43);
        MainSubmitter.traceError(new IllegalStateException());
        MainSubmitter.traceReturn();
        MainSubmitter.traceReturn();
        assertSame(open, handler.realTop());
        assertNull(open.getException());

        assertTrue(handler.setDisabled(false));
        MainSubmitter.traceEnter(43);
        assertSame(open, handler.realTop().getParent());
    }

    /** What {@code enable()} does besides must not happen in the middle of a frame's return. */
    @Test
    public void theFlagOfAHandlerIsSetWithoutEnableAndDisable() {
        LTraceHandler handler = new LTraceHandler(null, null, null) {
            @Override
            public void enable() {
                fail("enable");
            }

            @Override
            public void disable() {
                fail("disable");
            }
        };

        assertFalse(handler.setDisabled(true));
        assertTrue(handler.setDisabled(true));
        assertTrue(handler.setDisabled(false));
        assertFalse(handler.setDisabled(false));
    }

    @Test
    public void theCurrentHandlerIsTheThreadsOwnAndNullWithoutATracer() throws Exception {
        TraceHandler own = agentInstance.getTracer().getHandler();
        assertSame(own, MainSubmitter.currentHandler());
        TraceHandler[] other = new TraceHandler[1];
        Thread thread = new Thread(() -> other[0] = MainSubmitter.currentHandler());
        thread.start();
        thread.join();
        assertNotNull(other[0]);
        assertNotSame(own, other[0]);

        MainSubmitter.setTracer(null);
        assertNull(MainSubmitter.currentHandler());
    }
}
