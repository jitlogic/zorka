package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.core.test.support.AsciiJvm;
import org.junit.Test;

/** The text outputs send UTF-8 whatever the platform charset of the monitored application is. */
public class AsciiJvmOutputsUnitTest {

    @Test
    public void testOutputsSendUtf8WhenThePlatformCharsetIsAscii() throws Exception {
        AsciiJvm.run(AsciiJvmOutputChecks.class);
    }
}
