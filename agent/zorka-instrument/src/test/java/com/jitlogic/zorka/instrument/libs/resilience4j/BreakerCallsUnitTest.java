package com.jitlogic.zorka.instrument.libs.resilience4j;

import org.junit.Test;

import java.lang.ref.WeakReference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@link BreakerCalls}: the open protected calls of a thread and the result being reported on it. */
public class BreakerCallsUnitTest {

    private final BreakerCalls calls = new BreakerCalls();
    private final Object a = new Object();
    private final Object b = new Object();

    @Test
    public void nestedCallsEndInTheReverseOrder() {
        Object outer = calls.push(a);
        Object inner = calls.push(b);
        Object innermost = calls.push(a);

        assertSame(innermost, calls.pop(a));
        assertSame(inner, calls.pop(b));
        assertSame(outer, calls.pop(a));
        assertTrue(calls.idle());
    }

    @Test
    public void anOutcomeEndsTheTopmostCallOfItsBreakerAndLeavesTheOthers() {
        Object outer = calls.push(a);
        Object inner = calls.push(b);

        assertSame(outer, calls.pop(a));
        assertNull(calls.pop(a));
        assertFalse(calls.idle());
        assertSame(inner, calls.pop(b));
        assertTrue(calls.idle());
    }

    @Test
    public void anOutcomeWithoutACallHasNoEntry() {
        assertNull(calls.pop(a));
        assertTrue(calls.idle());
    }

    @Test
    public void anotherThreadHasNoEntryOfThisOne() throws Exception {
        calls.push(a);
        Object[] seen = {"not run"};
        Thread t = new Thread(() -> seen[0] = calls.pop(a));
        t.start();
        t.join(10000);
        assertNull(seen[0]);
        assertNotNull(calls.pop(a));
    }

    @Test
    public void theNinthCallDropsTheOldest() {
        Object[] entries = new Object[9];
        for (int i = 0; i < 9; i++) {
            entries[i] = calls.push(a);
        }
        for (int i = 8; i >= 1; i--) {
            assertSame(entries[i], calls.pop(a));
        }
        assertNull(calls.pop(a));
        assertTrue(calls.idle());
    }

    @Test
    public void aLeftoverEntryDoesNotHoldItsBreaker() throws Exception {
        Object breaker = new Object();
        WeakReference<Object> ref = new WeakReference<Object>(breaker);
        calls.push(breaker);
        breaker = null;
        for (int i = 0; i < 100 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(ref.get());

        Object entry = calls.push(a);
        assertSame(entry, calls.pop(a));
        assertNull(calls.pop(a));
    }

    @Test
    public void aResultIsUnreportedUntilItsBreakerReportsIt() {
        Object previous = calls.beginResult(a);
        assertFalse(calls.idle());
        calls.reported(b);
        assertTrue(calls.endResult(a, previous));
        assertTrue(calls.idle());

        previous = calls.beginResult(a);
        calls.reported(a);
        assertFalse(calls.endResult(a, previous));
        assertTrue(calls.idle());
    }

    @Test
    public void aResultInsideAnotherLeavesTheOuterOneAsItWas() {
        Object none = calls.beginResult(a);
        Object outer = calls.beginResult(b);
        calls.reported(b);
        assertFalse(calls.endResult(b, outer));
        assertTrue(calls.endResult(a, none));
        assertTrue(calls.idle());
    }

    @Test
    public void thePermissionAFrameAsksForHasNoEntryAndTheNextOneHas() {
        Object frame = calls.enter(true);
        assertNull(calls.push(a));
        Object entry = calls.push(a);
        assertNotNull(entry);
        assertSame(entry, calls.pop(a));
        calls.leave(frame);
        assertTrue(calls.idle());
    }

    @Test
    public void inAFrameThatDoesNotAskTheFirstPermissionHasAnEntry() {
        Object frame = calls.enter(false);
        assertNotNull(calls.push(a));
        calls.leave(frame);
        assertTrue(calls.idle());
    }

    @Test
    public void anOutcomeInAFrameDoesNotSeeTheEntriesBelowIt() {
        Object below = calls.push(a);
        Object frame = calls.enter(true);
        assertNull(calls.push(a));
        assertNull(calls.pop(a));
        calls.leave(frame);
        assertSame(below, calls.pop(a));
        assertTrue(calls.idle());
    }

    @Test
    public void leavingAFrameDropsWhatIsLeftAboveIt() {
        Object below = calls.push(a);
        Object frame = calls.enter(false);
        calls.push(a);
        calls.push(b);
        calls.leave(frame);
        assertNull(calls.pop(b));
        assertSame(below, calls.pop(a));
        assertTrue(calls.idle());
    }

    @Test
    public void nestedFramesAreLeftOneByOne() {
        Object outer = calls.enter(true);
        assertNull(calls.push(a));
        Object between = calls.push(a);
        Object inner = calls.enter(false);
        assertNull(calls.pop(a));
        calls.leave(inner);
        assertSame(between, calls.pop(a));
        assertNull(calls.pop(a));
        calls.leave(outer);
        assertTrue(calls.idle());
    }

    @Test
    public void aFramePushedOutByNewerCallsTakesThemAllWithIt() {
        calls.push(b);
        Object frame = calls.enter(false);
        for (int i = 0; i < 8; i++) {
            calls.push(a);
        }
        calls.leave(frame);
        assertNull(calls.pop(a));
        assertNull(calls.pop(b));
        assertTrue(calls.idle());
    }

    @Test
    public void leavingNoFrameDoesNothing() {
        Object entry = calls.push(a);
        calls.leave(null);
        calls.leave("not a frame");
        calls.leave(entry);
        assertSame(entry, calls.pop(a));
        calls.leave(null);
        assertTrue(calls.idle());
    }

    @Test
    public void aFrameLeftDuringAResultKeepsTheThreadUntilTheResultEnds() {
        Object frame = calls.enter(false);
        Object previous = calls.beginResult(a);
        calls.leave(frame);
        assertFalse(calls.idle());
        assertTrue(calls.endResult(a, previous));
        assertTrue(calls.idle());
    }
}
