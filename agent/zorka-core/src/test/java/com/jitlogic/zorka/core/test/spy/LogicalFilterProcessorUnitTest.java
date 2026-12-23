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
package com.jitlogic.zorka.core.test.spy;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.spy.plugins.LogicalFilterProcessor;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.plugins.LogicalFilterProcessor.*;
import static org.junit.Assert.*;

/** Which members of a logical filter run, what they are given and what the filter returns, per mode. */
public class LogicalFilterProcessorUnitTest {

    private final Map<String, Object> original = new HashMap<>();
    private final Map<String, Object> replaced = new HashMap<>();

    /** Name of each member that ran, with the record it was given. */
    private final List<String> ran = new ArrayList<>();

    private SpyProcessor member(String name, Map<String, Object> result) {
        return record -> {
            ran.add(name + (record == original ? ":original" : record == replaced ? ":replaced" : ":other"));
            return result;
        };
    }

    private SpyProcessor pass(String name) {
        return record -> member(name, record).process(record);
    }

    private SpyProcessor drop(String name) {
        return member(name, null);
    }

    private SpyProcessor replace(String name) {
        return member(name, replaced);
    }

    private Map<String, Object> run(int mode, SpyProcessor... members) {
        ran.clear();
        return new LogicalFilterProcessor(mode, members).process(original);
    }

    private void assertRan(String... expected) {
        assertEquals(List.of(expected), ran);
    }

    @Test
    public void testNoneRunsAllMembersAndReturnsTheLastRecord() {
        assertSame(replaced, run(FILTER_NONE, pass("a"), replace("b"), pass("c")));
        assertRan("a:original", "b:original", "c:replaced");
    }

    @Test
    public void testNoneGivesBackTheOriginalRecordWhenAMemberDropsIt() {
        assertSame(original, run(FILTER_NONE, replace("a"), drop("b"), pass("c")));
        assertRan("a:original", "b:replaced");
    }

    @Test
    public void testAndPassesTheRecordOnAndStopsAtTheFirstDrop() {
        assertSame(replaced, run(FILTER_AND, replace("a"), pass("b")));
        assertRan("a:original", "b:replaced");

        assertNull(run(FILTER_AND, pass("a"), drop("b"), pass("c")));
        assertRan("a:original", "b:original");
    }

    @Test
    public void testOrStopsAtTheFirstRecordAndGivesEveryMemberTheOriginal() {
        assertSame(replaced, run(FILTER_OR, drop("a"), replace("b"), pass("c")));
        assertRan("a:original", "b:original");

        assertSame(original, run(FILTER_OR, pass("a"), replace("b")));
        assertRan("a:original");

        assertNull(run(FILTER_OR, drop("a"), drop("b")));
        assertRan("a:original", "b:original");
    }

    @Test
    public void testWithoutMembersTheRecordIsReturned() {
        for (int mode : new int[]{FILTER_NONE, FILTER_OR, FILTER_AND}) {
            assertSame(original, run(mode));
            assertSame(original, run(mode, (SpyProcessor) null, null));
        }
    }

    @Test
    public void testNullMembersAreSkipped() {
        assertSame(original, run(FILTER_AND, null, pass("a"), null));
        assertRan("a:original");
    }

    @Test
    public void testWithAppendsMembersToACopy() {
        LogicalFilterProcessor first = new LogicalFilterProcessor(FILTER_AND, pass("a"));
        LogicalFilterProcessor both = first.with(null, pass("b"));

        assertSame(original, both.process(original));
        assertRan("a:original", "b:original");

        ran.clear();
        assertSame(original, first.process(original));
        assertRan("a:original");

        ran.clear();
        assertNull(both.with(drop("c")).process(original));
        assertRan("a:original", "b:original", "c:original");
    }

    @Test
    public void testExceptionOfAMemberPassesThrough() {
        RuntimeException boom = new RuntimeException("boom");
        for (int mode : new int[]{FILTER_NONE, FILTER_OR, FILTER_AND}) {
            try {
                run(mode, record -> {
                    throw boom;
                }, pass("a"));
                fail("the exception of the member is not caught");
            } catch (RuntimeException e) {
                assertSame(boom, e);
            }
            assertRan();
        }
    }
}
