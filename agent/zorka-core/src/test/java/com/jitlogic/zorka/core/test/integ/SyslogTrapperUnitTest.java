package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.core.integ.SyslogLib;
import com.jitlogic.zorka.core.integ.SyslogTrapper;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * The packet {@link SyslogTrapper} makes of a log record with an exception. The trapper is never started, so nothing
 * is sent. A hostile exception is never handed to JUnit, which could not print it.
 */
public class SyslogTrapperUnitTest {

    /** {@code getMessage} throws. */
    private static class Hostile extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile");
        }
    }

    /** @return the text after the tag of the packet made of one {@code trap} call */
    private static String trapped(Throwable e) {
        final List<String> packets = new ArrayList<String>();
        SyslogTrapper trapper = new SyslogTrapper("127.0.0.1", "host", SyslogLib.F_LOCAL0) {
            @Override
            public boolean submit(String packet) {
                packets.add(packet);
                return true;
            }
        };

        trapper.trap(ZorkaLogLevel.ERROR, "tag", "message", e);

        assertEquals(1, packets.size());
        return packets.get(0).substring(packets.get(0).indexOf(" tag ") + " tag ".length());
    }

    @Test
    public void exceptionMessageFollowsTheLogMessage() {
        assertEquals("message: boom", trapped(new RuntimeException("boom")));
        assertEquals("message: null", trapped(new RuntimeException()));
    }

    @Test
    public void exceptionWhoseMessageCannotBeReadIsNamedByItsClass() {
        assertEquals("message: " + Hostile.class.getName(), trapped(new Hostile()));
    }
}
