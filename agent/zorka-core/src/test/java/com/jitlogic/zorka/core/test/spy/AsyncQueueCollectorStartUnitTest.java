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

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.spy.SpyContext;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.plugins.AsyncQueueCollector;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

/** {@link SpyLib#asyncCollector} must return a collector whose processing thread is already running. */
public class AsyncQueueCollectorStartUnitTest extends ZorkaFixture {

    @Test
    public void asyncCollectorProcessesSubmittedRecordOnItsOwnThread() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Thread> ran = new AtomicReference<Thread>();

        SpyDefinition sdef = spy.instance("x").onSubmit((SpyProcessor) r -> {
            ran.set(Thread.currentThread());
            done.countDown();
            return r;
        });
        SpyContext ctx = new SpyContext(sdef, "some.Class", "someMethod", "()V", 1);

        AsyncQueueCollector col = (AsyncQueueCollector) spy.asyncCollector();
        try {
            col.process(ZorkaUtil.map(".CTX", ctx, ".STAGE", SpyLib.ON_SUBMIT, ".STAGES", 0));

            assertTrue("record was not processed: collector thread not started",
                    done.await(5, TimeUnit.SECONDS));
            assertNotSame(Thread.currentThread(), ran.get());
            assertEquals("ZORKA-collect-queue-processor", ran.get().getName());
            assertEquals(0, col.getDroppedRecords());
            assertEquals(1, col.getSubmittedRecords());
        } finally {
            col.stop();
        }
    }
}
