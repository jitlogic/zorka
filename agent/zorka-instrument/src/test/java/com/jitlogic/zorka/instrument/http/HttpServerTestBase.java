package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Base of the server side tests of {@link HttpModule} that run scheduled tasks by hand: a test
 * {@code TaskScheduler}, the fixture with Module {@code http} and the records the tracer puts out.
 */
abstract class HttpServerTestBase {

    TestTaskScheduler taskScheduler;
    InstrumentFixture fixture;
    HttpModule http;
    final List<TraceRecord> out = Collections.synchronizedList(new ArrayList<TraceRecord>());
    private TaskScheduler savedScheduler;

    @Before
    public void setUp() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
    }

    @After
    public void tearDown() throws Exception {
        if (fixture != null) {
            fixture.close();
        }
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    /** The fixture of {@link #start}; a test class adds its own properties here. */
    InstrumentFixture.Builder builder() {
        return InstrumentFixture.builder().tracer(true).modules("http").prop("tracer.min.trace.time", "0");
    }

    /** Starts the fixture with {@link #builder} and the given property names and values. */
    final void start(String... props) {
        InstrumentFixture.Builder b = builder();
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
        http = fixture.module(HttpModule.class);
        fixture.agent().getTracerLib().output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return out.add((TraceRecord) obj);
            }
        });
    }
}
