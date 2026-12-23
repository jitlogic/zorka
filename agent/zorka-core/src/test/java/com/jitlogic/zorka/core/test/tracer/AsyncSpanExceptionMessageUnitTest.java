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

package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.SymbolicException;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** {@code tracer.exception.message.exclude} on the exception of an Async Span. */
public class AsyncSpanExceptionMessageUnitTest extends AsyncSpanTestBase {

    @After
    public void restoreRule() {
        tracer.setTracerExceptionMessageExclude(Collections.<String>emptyList());
    }

    private void excludeMessagesOf(String prefix) {
        tracer.setTracerExceptionMessageExclude(Collections.singletonList(prefix));
    }

    /** Ends an Async Span with {@code e}, and gives the exception as submitted. */
    private SymbolicException submittedException(Throwable e) throws Exception {
        Object key = new Object();
        tracer.asyncSpanBegin("msg", key);

        assertNull("nothing reaches the application", invoke(fx, "end", key, e));

        assertEquals(1, out.size());
        SymbolicException ret = (SymbolicException) out.get(0).getException();
        assertEquals(e.getClass().getName(), name(ret.getClassId()));
        assertEquals(e.getStackTrace().length, ret.getStackTrace().length);
        return ret;
    }

    @Test
    public void exceptionOfAConfiguredClassIsSubmittedWithoutItsMessage() throws Exception {
        excludeMessagesOf("java.lang.IllegalState");

        SymbolicException ret = submittedException(new IllegalStateException("SECRET", new IOException("disk")));

        assertNull(ret.getMessage());
        assertEquals("java.io.IOException", name(ret.getCause().getClassId()));
        assertEquals("disk", ret.getCause().getMessage());
    }

    @Test
    public void wrapperOfAConfiguredExceptionIsSubmittedWithoutMessages() throws Exception {
        excludeMessagesOf("java.lang.IllegalState");

        SymbolicException ret = submittedException(new RuntimeException(new IllegalStateException("SECRET")));

        assertNull(ret.getMessage());
        assertEquals("java.lang.IllegalStateException", name(ret.getCause().getClassId()));
        assertNull(ret.getCause().getMessage());
    }

    @Test
    public void otherExceptionKeepsItsMessage() throws Exception {
        excludeMessagesOf("java.lang.IllegalState");

        assertEquals("boom", submittedException(new Exception("boom")).getMessage());
    }

    @Test
    public void emptyExcludeListKeepsEveryMessage() throws Exception {
        excludeMessagesOf("java.lang.IllegalState");
        tracer.setTracerExceptionMessageExclude(Collections.<String>emptyList());

        assertEquals("SECRET", submittedException(new IllegalStateException("SECRET")).getMessage());
    }

    @Test
    public void throwingGetCauseNeitherLosesTheSpanNorReachesTheApplication() throws Exception {
        excludeMessagesOf("java.lang.IllegalState");

        SymbolicException ret = submittedException(new RuntimeException("boom") {
            @Override
            public synchronized Throwable getCause() {
                throw new IllegalStateException("hostile");
            }
        });

        assertEquals("boom", ret.getMessage());
        assertNull(ret.getCause());
    }
}
