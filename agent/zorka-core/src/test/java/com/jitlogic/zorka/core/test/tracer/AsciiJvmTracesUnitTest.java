package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.core.test.support.AsciiJvm;
import org.junit.Test;

/** The trace strings are UTF-8 whatever the platform charset of the monitored application is. */
public class AsciiJvmTracesUnitTest {

    @Test
    public void testTraceStringsAreUtf8WhenThePlatformCharsetIsAscii() throws Exception {
        AsciiJvm.run(AsciiJvmTraceChecks.class);
    }
}
