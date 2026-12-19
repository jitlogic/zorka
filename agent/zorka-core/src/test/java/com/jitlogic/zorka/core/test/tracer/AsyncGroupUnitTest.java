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

import com.jitlogic.zorka.common.tracedata.TraceGroup;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/** The trace group decision table: a Span and its cross-thread members are submitted or dropped together. */
public class AsyncGroupUnitTest {

    private static TraceRecord rec() {
        return new TraceRecord(null);
    }

    @Test
    public void memberThatEndsBeforeTheOwnerIsPendingUntilOwnerDecides() {
        TraceGroup g = new TraceGroup();
        TraceRecord m1 = rec(), m2 = rec();

        assertEquals(TraceGroup.Decision.PENDING, g.memberEnded(m1, false));
        assertEquals(TraceGroup.Decision.PENDING, g.memberEnded(m2, false));
        assertEquals(TraceGroup.State.OPEN, g.getState());

        List<TraceRecord> drained = g.close(true);

        assertEquals(TraceGroup.State.SUBMITTED, g.getState());
        assertEquals(2, drained.size());
        assertSame(m1, drained.get(0));
        assertSame(m2, drained.get(1));
    }

    @Test
    public void ownerClosedWithoutOwnSubmitDropsPendingAndLaterMembers() {
        TraceGroup g = new TraceGroup();
        g.memberEnded(rec(), false);

        List<TraceRecord> drained = g.close(false);

        assertEquals(TraceGroup.State.DROPPED, g.getState());
        assertEquals(1, drained.size());
        assertEquals(TraceGroup.Decision.DROP, g.memberEnded(rec(), false));
    }

    @Test
    public void memberAfterSubmittedOwnerIsSubmitted() {
        TraceGroup g = new TraceGroup();
        g.close(true);

        assertEquals(TraceGroup.Decision.SUBMIT, g.memberEnded(rec(), false));
    }

    @Test
    public void memberWithOwnSubmitIsSubmittedAndKeepsTheOwnerOpenGroup() {
        TraceGroup g = new TraceGroup();

        assertEquals(TraceGroup.Decision.SUBMIT, g.memberEnded(rec(), true));
        assertEquals(TraceGroup.State.OPEN, g.getState());

        g.close(false); // owner's own rule says drop, but a member wanted the trace

        assertEquals(TraceGroup.State.SUBMITTED, g.getState());
    }

    @Test
    public void memberWithOwnSubmitIsSubmittedEvenWhenOwnerDropped() {
        TraceGroup g = new TraceGroup();
        g.close(false);

        assertEquals(TraceGroup.Decision.SUBMIT, g.memberEnded(rec(), true));
        assertEquals(TraceGroup.State.DROPPED, g.getState());
    }

    @Test
    public void pendingListIsBoundedAt256() {
        TraceGroup g = new TraceGroup();

        for (int i = 0; i < 256; i++) {
            assertEquals(TraceGroup.Decision.PENDING, g.memberEnded(rec(), false));
        }
        assertEquals(TraceGroup.Decision.OVERFLOW, g.memberEnded(rec(), false));

        assertEquals(256, g.close(true).size());
    }

    @Test
    public void closeIsDoneOnce() {
        TraceGroup g = new TraceGroup();
        g.memberEnded(rec(), false);
        g.close(true);

        assertTrue(g.close(false).isEmpty());
        assertEquals(TraceGroup.State.SUBMITTED, g.getState());
    }
}
