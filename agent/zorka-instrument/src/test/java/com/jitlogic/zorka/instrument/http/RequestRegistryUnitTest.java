package com.jitlogic.zorka.instrument.http;

import org.junit.Test;

import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

/** The keyed registry of server requests, with an injected clock: identity keys, the size bound, expiry. */
public class RequestRegistryUnitTest {

    private final AtomicLong now = new AtomicLong(1000L);
    private final List<ServerRequest> expired = new ArrayList<ServerRequest>();

    private RequestRegistry<ServerRequest> registry(int max, long timeout) {
        return new RequestRegistry<ServerRequest>(max, timeout, now::get, expired::add);
    }

    private static ServerRequest req() {
        return new ServerRequest(0L, "GET", false);
    }

    /** A request whose dispatch has ended (an async request waiting for its terminal event). */
    private static ServerRequest dispatched() {
        ServerRequest r = req();
        r.dispatched();
        return r;
    }

    /** Simulates the collection of the referent of the request's registry key {@code i}. */
    private static void collect(ServerRequest r, int i) {
        Reference<?> h = (Reference<?>) r.keyHandles().get(i);
        h.clear();
        h.enqueue();
    }

    @Test
    public void keysAreComparedByIdentity() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req();
        String key = new String("k");

        assertTrue(r.put(key, a));
        assertSame(a, r.get(key));
        assertNull(r.get(new String("k")));
        assertNull(r.get(null));
    }

    @Test
    public void aKeyHeldByAnotherRequestStays() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req(), b = req();
        Object key = new Object();

        assertTrue(r.put(key, a));
        assertTrue("same request again", r.put(key, a));
        assertFalse(r.put(key, b));
        assertSame(a, r.get(key));
        assertEquals(1, r.size());
    }

    @Test
    public void equalButNotIdenticalKeysNameTheirOwnRequests() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req(), b = req();
        String k1 = new String("k"), k2 = new String("k");
        r.put(k1, a);
        r.put(k2, b);

        assertSame(a, r.get(k1));
        assertSame(b, r.get(k2));
        assertNull(r.get("k"));
        r.remove(a);
        assertNull(r.get(k1));
        assertSame(b, r.get(k2));
    }

    /** @return two objects with one identity hash */
    private static Object[] colliding() {
        Map<Integer, Object> seen = new HashMap<Integer, Object>();
        for (int i = 0; i < 5000000; i++) {
            Object o = new Object();
            Object other = seen.put(System.identityHashCode(o), o);
            if (other != null) {
                return new Object[]{other, o};
            }
        }
        throw new AssertionError("no two objects with one identity hash");
    }

    @Test
    public void keysOfOneIdentityHashAreToldApart() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req(), b = req();
        Object[] k = colliding();

        r.put(k[0], a);
        assertNull("another object of the same hash", r.get(k[1]));
        assertTrue(r.put(k[1], b));
        assertSame(a, r.get(k[0]));
        assertSame(b, r.get(k[1]));
        r.remove(a);
        assertNull(r.get(k[0]));
        assertSame(b, r.get(k[1]));
    }

    @Test
    public void manyKeysAreAllFoundAndAllRemoved() {
        RequestRegistry<ServerRequest> r = registry(200000, 100);
        List<Object> keys = new ArrayList<Object>();
        List<ServerRequest> reqs = new ArrayList<ServerRequest>();
        for (int i = 0; i < 100000; i++) {
            keys.add(new Object());
            reqs.add(req());
            assertTrue(r.put(keys.get(i), reqs.get(i)));
        }
        for (int i = 0; i < keys.size(); i++) {
            assertSame(reqs.get(i), r.get(keys.get(i)));
        }
        for (ServerRequest q : reqs) {
            r.remove(q);
        }
        assertEquals(0, r.size());
        assertNull(r.get(keys.get(0)));
    }

    @Test
    public void aKeyWhoseReferentWasCollectedIsNoLongerFound() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req(), b = req();
        Object key = new Object(), other = new Object();
        r.put(key, a);
        r.put(other, b);

        ((Reference<?>) a.keyHandles().get(0)).clear(); // cleared, not enqueued yet

        assertNull(r.get(key));
        assertSame(b, r.get(other));
        assertEquals("its place is freed when it is enqueued", 2, r.size());
        collect(a, 0);
        r.sweep();
        assertEquals(1, r.size());
        assertTrue(a.keyHandles().isEmpty());
    }

    @Test
    public void theHandlesOfARequestKeepTheirOrder() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req();
        Object[] keys = {new Object(), new Object(), new Object()};
        for (Object k : keys) {
            r.put(k, a);
        }
        List<Object> handles = a.keyHandles();
        assertEquals(3, handles.size());
        for (int i = 0; i < 3; i++) {
            assertSame(keys[i], ((Reference<?>) handles.get(i)).get());
        }

        collect(a, 0);
        r.sweep();

        assertEquals(handles.subList(1, 3), a.keyHandles());
        assertEquals(handles.subList(1, 3), a.takeKeys());
        assertTrue(a.keyHandles().isEmpty());
    }

    /** Requests of several threads on one registry: each finds its own ones, and nothing stays behind. */
    @Test
    public void putGetAndRemoveFromSeveralThreads() throws Exception {
        final RequestRegistry<ServerRequest> r = registry(100000, 100);
        final AtomicInteger wrong = new AtomicInteger();
        final Object shared = new Object();
        final ServerRequest held = req();
        r.put(shared, held);
        Thread[] threads = new Thread[4];
        for (int t = 0; t < threads.length; t++) {
            threads[t] = new Thread(() -> {
                for (int i = 0; i < 20000; i++) {
                    Object k1 = new Object(), k2 = new Object();
                    ServerRequest a = req();
                    boolean ok = r.put(k1, a) && r.put(k2, a) && r.get(k1) == a && r.get(k2) == a;
                    r.remove(a);
                    if (!ok || r.get(k1) != null || r.get(k2) != null || r.get(shared) != held) {
                        wrong.incrementAndGet();
                    }
                }
            });
            threads[t].start();
        }
        for (Thread t : threads) {
            t.join(60000);
            assertFalse("still running", t.isAlive());
        }
        assertEquals(0, wrong.get());
        assertEquals(1, r.size());
    }

    /** The first two keys of an empty registry race: the loser of the {@code put} always finds the winner. */
    @Test
    public void theLoserOfARacingPutFindsTheWinner() throws Exception {
        final int rounds = 50000;
        final List<RequestRegistry<ServerRequest>> regs = new ArrayList<RequestRegistry<ServerRequest>>();
        for (int i = 0; i < rounds; i++) {
            regs.add(registry(10, 100));
        }
        final Object key = new Object();
        final AtomicInteger[] turn = {new AtomicInteger(), new AtomicInteger()};
        final AtomicInteger missed = new AtomicInteger();
        Thread[] threads = new Thread[2];
        for (int t = 0; t < 2; t++) {
            final int me = t;
            threads[t] = new Thread(() -> {
                for (int i = 0; i < rounds; i++) {
                    RequestRegistry<ServerRequest> r = regs.get(i);
                    ServerRequest a = req();
                    turn[me].set(i + 1);
                    while (turn[1 - me].get() < i + 1) {
                        Thread.yield();
                    }
                    if (!r.put(key, a) && r.get(key) == null) {
                        missed.incrementAndGet();
                    }
                }
            });
            threads[t].start();
        }
        for (Thread t : threads) {
            t.join(30000);
            assertFalse("still running", t.isAlive());
        }
        assertEquals(0, missed.get());
    }

    @Test
    public void replaceMovesAKeyOnlyFromTheExpectedRequest() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req(), b = req(), c = req();
        Object k1 = new Object(), k2 = new Object();
        r.put(k1, a);
        r.put(k2, b);

        assertFalse("held by a", r.replace(k1, c, b));
        assertFalse("unknown key", r.replace(new Object(), a, b));
        assertTrue(r.replace(k1, a, b));
        assertSame(b, r.get(k1));
        assertEquals(2, r.size());
        r.remove(a);
        assertSame("a holds no key any more", b, r.get(k1));
        r.remove(b);
        assertEquals(0, r.size());
        assertNull(r.get(k1));
    }

    @Test
    public void removeTakesEveryKeyOfTheRequest() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req();
        Object k1 = new Object(), k2 = new Object();
        r.put(k1, a);
        r.put(k2, a);

        r.remove(a);

        assertNull(r.get(k1));
        assertNull(r.get(k2));
        assertEquals(0, r.size());
    }

    @Test
    public void boundRefusesKeysBeyondMax() {
        RequestRegistry<ServerRequest> r = registry(2, 100);
        assertTrue(r.put(new Object(), req()));
        assertTrue(r.put(new Object(), req()));
        Object third = new Object();

        assertFalse(r.put(third, req()));
        assertNull(r.get(third));
        assertEquals(2, r.size());
    }

    @Test
    public void expiredRequestIsRemovedAtLookupAndReported() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = dispatched();
        Object key = new Object();
        r.put(key, a);

        now.addAndGet(100);
        assertSame("not yet", a, r.get(key));
        now.addAndGet(1);

        assertNull(r.get(key));
        assertEquals(1, expired.size());
        assertSame(a, expired.get(0));
        assertEquals(0, r.size());
    }

    @Test
    public void sweepExpiresWithoutLookup() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = dispatched(), b = dispatched();
        r.put(new Object(), a);
        now.addAndGet(50);
        Object kb = new Object();
        r.put(kb, b);
        now.addAndGet(60);

        r.sweep();

        assertEquals(1, expired.size());
        assertSame(a, expired.get(0));
        assertSame(b, r.get(kb));
    }

    @Test
    public void aRequestWithALimitOfItsOwnOutlivesTheTimeoutUntilThatLimit() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = dispatched(), plain = dispatched();
        a.maxAge = 500;
        Object key = new Object(), plainKey = new Object();
        r.put(key, a);
        r.put(plainKey, plain);

        now.addAndGet(101);
        r.sweep();
        assertSame(a, r.get(key));
        assertNull(r.get(plainKey));
        assertEquals(Collections.singletonList(plain), expired);

        now.addAndGet(399);
        r.sweep();
        assertSame("not yet", a, r.get(key));
        now.addAndGet(1);
        assertNull(r.get(key));
        assertEquals(0, r.size());
    }

    @Test
    public void restampGivesTheRequestTheDefaultTimeoutFromNow() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = dispatched();
        a.maxAge = 500;
        Object key = new Object();
        r.put(key, a);
        now.addAndGet(300);

        r.restamp(a);

        assertSame("not dropped at once, though older than the default timeout", a, r.get(key));
        now.addAndGet(100);
        assertSame(a, r.get(key));
        now.addAndGet(1);
        assertNull("no longer the limit of its own", r.get(key));
    }

    @Test
    public void expiryCountsFromTheFirstRegistration() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = dispatched();
        Object k1 = new Object(), k2 = new Object();
        r.put(k1, a);
        now.addAndGet(90);
        r.put(k2, a);
        now.addAndGet(20);

        assertNull(r.get(k2));
        assertNull(r.get(k1));
        assertEquals(0, r.size());
    }

    @Test
    public void aRequestStillInItsDispatchNeverExpires() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req();
        Object key = new Object();
        r.put(key, a);
        now.addAndGet(1000);

        r.sweep();
        assertSame("a slow sync request keeps its hand-off key", a, r.get(key));
        assertTrue(expired.isEmpty());

        a.dispatched();
        assertNull(r.get(key));
        assertEquals(1, expired.size());
    }

    @Test
    public void aCollectedHandOffKeyRemovesOnlyItsHandle() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = dispatched();
        Object async = new Object(), handOff = new Object();
        r.put(async, a);
        a.asyncKey(async);
        r.put(handOff, a);

        collect(a, 1);
        r.sweep();

        assertTrue("no expiry: the request can still be ended through its async key", expired.isEmpty());
        assertSame(a, r.get(async));
        assertEquals(1, r.size());
        assertEquals(1, a.keyHandles().size());
    }

    @Test
    public void aCollectedKeyOfASyncRequestInItsDispatchRemovesOnlyItsHandle() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req();
        Object k1 = new Object(), k2 = new Object();
        r.put(k1, a);
        r.put(k2, a);

        collect(a, 0);
        r.sweep();

        assertTrue(expired.isEmpty());
        assertSame(a, r.get(k2));
        assertEquals(1, r.size());
    }

    @Test
    public void aCollectedAsyncKeyExpiresTheRequestUnderAllItsKeys() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = dispatched();
        Object async = new Object(), handOff = new Object();
        r.put(async, a);
        a.asyncKey(async);
        r.put(handOff, a);

        a.asyncKey(null); // the async key's referent is collected: its weak references are cleared together
        collect(a, 0);
        r.sweep();

        assertEquals(1, expired.size());
        assertSame(a, expired.get(0));
        assertNull(r.get(handOff));
        assertEquals(0, r.size());
    }

    @Test
    public void emptyRegistryLookupIsCheap() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        assertNull(r.get(new Object()));
        r.sweep();
        assertTrue(expired.isEmpty());
    }

    @Test
    public void removeExceptKeepsOneKey() {
        RequestRegistry<ServerRequest> r = registry(10, 100);
        ServerRequest a = req();
        Object k1 = new Object(), k2 = new Object(), k3 = new Object();
        r.put(k1, a);
        r.put(k2, a);
        r.put(k3, a);

        r.removeExcept(a, k2);

        assertNull(r.get(k1));
        assertSame(a, r.get(k2));
        assertNull(r.get(k3));
        assertEquals(1, r.size());
        r.remove(a);
        assertEquals(0, r.size());
    }

    @Test
    public void fullRegistryEvictsALingeringRequestBeforeRefusing() {
        RequestRegistry<ServerRequest> r = registry(1, 100);
        ServerRequest lingering = dispatched();
        Object k1 = new Object(), k2 = new Object();
        assertTrue(r.put(k1, lingering));
        lingering.claim();
        lingering.lingering = true;

        assertTrue(r.put(k2, dispatched()));
        assertNull(r.get(k1));
        assertTrue("not reported as expired", expired.isEmpty());
    }

    /** An entry that counts how often a full registry asks whether it is done. */
    private static final class Asked extends RegistryEntry {
        private final AtomicLong asked;
        private boolean done;

        Asked(AtomicLong asked) {
            this.asked = asked;
        }

        @Override
        boolean expirable() {
            return false;
        }

        @Override
        boolean lostWithKey() {
            return false;
        }

        @Override
        boolean evictable() {
            asked.incrementAndGet();
            return done;
        }
    }

    @Test
    public void aFullRegistryOfOpenRequestsIsNotScannedForEveryNewKey() {
        final int max = 32;
        AtomicLong asked = new AtomicLong();
        RequestRegistry<Asked> r = new RequestRegistry<Asked>(max, Long.MAX_VALUE, now::get, e -> { });
        List<Object> keys = new ArrayList<Object>();
        List<Asked> held = new ArrayList<Asked>();
        for (int i = 0; i < max; i++) {
            keys.add(new Object());
            held.add(new Asked(asked));
            assertTrue(r.put(keys.get(i), held.get(i)));
        }

        for (int i = 0; i < 100; i++) {
            assertFalse(r.put(new Object(), new Asked(asked)));
        }
        assertEquals("one scan for 100 refused keys", max, asked.get());

        held.get(0).done = true;
        now.addAndGet(RequestRegistry.SCAN_PAUSE_NANOS - 1);
        assertFalse(r.put(new Object(), new Asked(asked)));
        assertEquals(max, asked.get());

        now.addAndGet(1);
        assertTrue("after the pause a done request makes room", r.put(new Object(), new Asked(asked)));
        assertNull(r.get(keys.get(0)));

        r.remove(held.get(1));
        assertTrue("room made meanwhile is used without a scan", r.put(new Object(), new Asked(asked)));
        assertEquals(2 * max, asked.get());
    }

    @Test
    public void aScanThatMadeRoomIsFollowedByTheNextOneAtOnce() {
        AtomicLong asked = new AtomicLong();
        RequestRegistry<Asked> r = new RequestRegistry<Asked>(4, Long.MAX_VALUE, now::get, e -> { });
        List<Object> keys = new ArrayList<Object>();
        for (int i = 0; i < 40; i++) {
            Asked a = new Asked(asked);
            a.done = true;
            keys.add(new Object());
            assertTrue("key " + i, r.put(keys.get(i), a));
        }
    }
}
