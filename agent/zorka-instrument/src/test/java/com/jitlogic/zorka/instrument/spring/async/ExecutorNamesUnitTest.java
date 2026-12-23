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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.spring.async;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The {@code executor.name} rule. */
public class ExecutorNamesUnitTest {

    private InstrumentFixture f;
    private Dyn dyn;

    @Before
    public void start() {
        f = InstrumentFixture.builder().modules("spring/async").start();
        dyn = f.slots().get(0).context().dyn();
    }

    @After
    public void stop() {
        f.close();
    }

    @SuppressWarnings("unused")
    private static class Creator {
        private final String prefix;

        Creator(String prefix) {
            this.prefix = prefix;
        }

        public String getThreadNamePrefix() {
            return prefix;
        }
    }

    @SuppressWarnings("unused")
    private static class Configured extends Creator {
        private final String beanName;

        Configured(String prefix, String beanName) {
            super(prefix);
            this.beanName = beanName;
        }
    }

    private static final class Pool extends Configured {
        Pool(String prefix, String beanName) {
            super(prefix, beanName);
        }
    }

    @Test
    public void theBeanNameComesFirst() {
        assertEquals("mailExecutor", ExecutorNames.of(dyn, new Pool("mail-", "mailExecutor")));
    }

    @Test
    public void withoutABeanNameItIsThePrefixWithoutOneDash() {
        assertEquals("work", ExecutorNames.of(dyn, new Pool("work-", null)));
        assertEquals("work", ExecutorNames.of(dyn, new Pool("work-", "")));
        assertEquals("work", ExecutorNames.of(dyn, new Creator("work")));
        assertEquals("work-", ExecutorNames.of(dyn, new Creator("work--")));
    }

    @Test
    public void anExecutorWithoutNamesHasNone() {
        assertNull(ExecutorNames.of(dyn, new Creator("")));
        assertNull(ExecutorNames.of(dyn, new Creator("-")));
        assertNull(ExecutorNames.of(dyn, new Creator(null)));
        assertNull(ExecutorNames.of(dyn, new Object()));
        assertNull(ExecutorNames.of(dyn, null));
    }

    @Test
    public void aThreadNameLosesItsNumberAndOneDash() {
        assertEquals("task", ExecutorNames.threadPrefix("task-7"));
        assertEquals("testPool", ExecutorNames.threadPrefix("testPool-1"));
        assertEquals("pool-3-thread", ExecutorNames.threadPrefix("pool-3-thread-7"));
        assertEquals("main", ExecutorNames.threadPrefix("main"));
        assertEquals("42", ExecutorNames.threadPrefix("42"));
        assertEquals("-7", ExecutorNames.threadPrefix("-7"));
        assertNull(ExecutorNames.threadPrefix(""));
        assertNull(ExecutorNames.threadPrefix(null));
    }
}
