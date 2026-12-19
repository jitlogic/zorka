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

package com.jitlogic.zorka.core.test.mod;

import com.jitlogic.zorka.api.ModuleLog;
import com.jitlogic.zorka.core.mod.ModuleLogImpl;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * A {@link ModuleLog} message reaches the trapper with its {@code {}} placeholders already filled, so that
 * trappers formatting with {@code String.format} (as the file trapper does) log it as is.
 */
public class ModuleLogUnitTest extends ZorkaFixture {

    /** Records traps and the text a {@code String.format}-style trapper (as {@code FileTrapper}) would write. */
    private static class FormattingTrapper implements ZorkaTrapper {

        final List<ZorkaLogLevel> levels = new ArrayList<ZorkaLogLevel>();
        final List<String> texts = new ArrayList<String>();
        final List<Throwable> exceptions = new ArrayList<Throwable>();
        final List<Object[]> argLists = new ArrayList<Object[]>();

        @Override
        public synchronized void trap(ZorkaLogLevel logLevel, String tag, String msg, Throwable e, Object... args) {
            if (!"t/mod".equals(tag)) {
                return;
            }
            levels.add(logLevel);
            texts.add(format(msg, args));
            exceptions.add(e);
            argLists.add(args);
        }

        // Same as FileTrapper.format.
        private static String format(String message, Object... args) {
            if (args.length == 0) {
                return message;
            }
            try {
                return String.format(message, args);
            } catch (Exception e) {
                return "Invalid format '" + message + "': " + e;
            }
        }
    }

    private FormattingTrapper trapper;
    private ZorkaTrapper oldTrapper;
    private final ModuleLog log = new ModuleLogImpl("t/mod");

    @Before
    public void swapTrapper() {
        trapper = new FormattingTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
    }

    @After
    public void restoreTrapper() {
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    @Test
    public void placeholdersAreFilledBeforeTheTrapper() {
        log.info("stopped after {} requests", 3L);
        assertEquals(1, trapper.texts.size());
        assertEquals(ZorkaLogLevel.INFO, trapper.levels.get(0));
        assertEquals("stopped after 3 requests", trapper.texts.get(0));
        assertEquals(0, trapper.argLists.get(0).length);
    }

    @Test
    public void percentInMessageAndArgumentsStaysLiteral() {
        log.info("{} %", "50%");
        log.info("value {}", "%d");
        log.warn("100% done");
        assertEquals("50% %", trapper.texts.get(0));
        assertEquals("value %d", trapper.texts.get(1));
        assertEquals("100% done", trapper.texts.get(2));
    }

    @Test
    public void trailingThrowableIsTheExceptionNotAFormatArgument() {
        RuntimeException ex = new RuntimeException("boom");
        log.error("failed {}", 1, ex);
        log.error("x", ex);
        assertEquals("failed 1", trapper.texts.get(0));
        assertSame(ex, trapper.exceptions.get(0));
        assertEquals(0, trapper.argLists.get(0).length);
        assertEquals("x", trapper.texts.get(1));
        assertSame(ex, trapper.exceptions.get(1));
        assertEquals(0, trapper.argLists.get(1).length);
    }

    private static class ThrowingToString {
        @Override
        public String toString() {
            throw new IllegalStateException("boom");
        }
    }

    @Test
    public void argumentWhoseToStringThrowsIsReplacedByAMarker() {
        log.info("got {} and {}", new ThrowingToString(), 2);
        assertEquals(1, trapper.texts.size());
        assertEquals(ZorkaLogLevel.INFO, trapper.levels.get(0));
        assertEquals("got [toString() failed: java.lang.IllegalStateException] and 2", trapper.texts.get(0));
        assertEquals(0, trapper.argLists.get(0).length);
    }

    @Test
    public void throwingToStringKeepsTheTrailingThrowable() {
        RuntimeException ex = new RuntimeException("boom");
        log.error("x {}", new ThrowingToString(), ex);
        assertEquals("x [toString() failed: java.lang.IllegalStateException]", trapper.texts.get(0));
        assertSame(ex, trapper.exceptions.get(0));
        assertEquals(0, trapper.argLists.get(0).length);
    }

    @Test
    public void nullMessageDoesNotThrow() {
        log.info(null);
        assertEquals("null", trapper.texts.get(0));
    }
}
