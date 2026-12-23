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

package com.jitlogic.zorka.instrument.http;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One client request: the open request of a thread (begun by an outer begin point or, without one, by a wire
 * client), or a keyed request (an Async Span under an application object, ended on any thread). A thread request is
 * used by its thread, except through the keys claimed to it ({@link HttpModule#claimClientRequest}): those report
 * status and resends to it from other threads until it ends. A detached slot ({@link #detached}) stands in front of
 * a thread request while code runs whose own requests are no part of it. A covering slot ({@link #covering}) is no
 * request: it stands on a thread while code runs whose requests another client Span stands for.
 */
final class ClientSlot extends RegistryEntry {

    /** How long after its end a request stays in a full registry to block a late re-begin of its keys (1 s). */
    static final long REBEGIN_GRACE_NANOS = 1000000000L;

    final long start;
    /** Method and address: of the begin point, or (an outer one without a URL) of its first wire call. */
    private volatile String method;
    private volatile String address;
    /** An outer begin point gave no URL: the first wire call with one gives it (see {@link #adoptUrl}). */
    private boolean urlWanted;
    /** True when a wire record owns the slot (no outer begin point). */
    final boolean wire;
    /** True when the outer begin point holds no request headers: every wire attempt injects. */
    final boolean injectAtWire;
    final boolean traced;
    /** Key of a keyed request; null for a thread request. */
    private final WeakReference<Object> key;
    /** The slot a detached one stands in front of; null in every other slot. */
    final ClientSlot outer;
    /** A covering slot: client begin points of this thread open, claim and inject nothing. */
    final boolean covering;

    /** Attempts made for this request (wire calls and {@link HttpModule#clientAttempt} Probes). */
    private int attempts;
    /** Keys that {@link HttpModule#asyncClientBegin} claimed to this request: one attempt each at least. */
    private int claims;
    /** Resends a Probe saw besides the wire calls (redirects followed inside one call). */
    private int resends;
    /** Last status a wire record or a claimed key reported. */
    volatile Object wireStatus;
    /** Trace context headers of the client Span, made once when the wire calls inject; null when they do not. */
    volatile Map<String, String> ctxHeaders;
    /** Keyed request: the next response is the final one. */
    volatile boolean lastResponse;

    /** Attributes the wire calls of a thread request reported for its Span, set when it ends (name to value). */
    private Map<String, Object> attrs;

    /** {@link System#nanoTime()} of the end, never 0 once ended; 0 while the request is open. */
    final AtomicLong endedAt = new AtomicLong();

    ClientSlot(long start, String method, String address, boolean wire, boolean injectAtWire, boolean traced) {
        this(start, method, address, wire, injectAtWire, traced, null);
    }

    ClientSlot(long start, String method, String address, boolean wire, boolean injectAtWire, boolean traced,
               Object key) {
        this(start, method, address, wire, injectAtWire, traced, key, wire ? 1 : 0);
    }

    /** @param attempts attempts made when the request opens (1 for a wire call that is an attempt itself) */
    ClientSlot(long start, String method, String address, boolean wire, boolean injectAtWire, boolean traced,
               Object key, int attempts) {
        this.outer = null;
        this.covering = false;
        this.start = start;
        this.method = method;
        this.address = address;
        this.wire = wire;
        this.injectAtWire = injectAtWire;
        this.traced = traced;
        this.key = key != null ? new WeakReference<Object>(key) : null;
        this.attempts = attempts;
    }

    private ClientSlot(ClientSlot outer) {
        this.outer = outer;
        this.start = outer.start;
        this.wire = false;
        this.injectAtWire = false;
        this.traced = false;
        this.key = null;
        this.covering = false;
        this.ctxHeaders = outer.ctxHeaders;
    }

    private ClientSlot() {
        this.outer = null;
        this.covering = true;
        this.start = 0;
        this.wire = false;
        this.injectAtWire = false;
        this.traced = false;
        this.key = null;
    }

    /** @return a slot under which the thread's requests are part of a client Span made elsewhere */
    static ClientSlot covering() {
        return new ClientSlot();
    }

    /**
     * @return a slot for requests made beside {@code outer} (by a client interceptor): it collects what their wire
     *         calls report and nobody reads it; they send the trace headers they would send within {@code outer}
     */
    static ClientSlot detached(ClientSlot outer) {
        return new ClientSlot(outer);
    }

    /** @return true when this is the keyed request of {@code k} (not a request {@code k} is claimed to) */
    boolean owns(Object k) {
        return key != null && k != null && key.get() == k;
    }

    /** @return true for the one call that ends the request */
    boolean end() {
        long now = System.nanoTime();
        return endedAt.compareAndSet(0, now != 0 ? now : 1);
    }

    boolean isEnded() {
        return endedAt.get() != 0;
    }

    /** Counts one attempt (a wire call, a hop of an async client); safe from any thread. */
    synchronized void addAttempt() {
        attempts++;
    }

    /** Counts one key claimed by a keyed begin point; safe from any thread. */
    synchronized void addClaim() {
        claims++;
    }

    String method() {
        return method;
    }

    String address() {
        return address;
    }

    /** Marks the request of an outer begin point that knows no URL. */
    synchronized void wantUrl() {
        urlWanted = true;
    }

    /** @return true while an outer request without a URL has not seen a wire call with one */
    synchronized boolean wantsUrl() {
        return urlWanted;
    }

    /** @return true for an outer request without a URL that saw no wire call, claimed key or attempt at all */
    synchronized boolean withoutWire() {
        return urlWanted && attempts == 0 && claims == 0;
    }

    /**
     * Takes method (unless the begin point gave one) and address from the first wire call that has a URL.
     *
     * @return true for that one call; false for a request that has its URL
     */
    synchronized boolean adoptUrl(String wireMethod, String wireAddress) {
        if (!urlWanted) {
            return false;
        }
        urlWanted = false;
        if (method == null) {
            method = wireMethod;
        }
        address = wireAddress;
        return true;
    }

    synchronized void setAttr(String name, Object value) {
        if (attrs == null) {
            attrs = new java.util.LinkedHashMap<String, Object>();
        }
        attrs.put(name, value);
    }

    /** @return a copy of the attributes reported for the Span; empty when none */
    synchronized Map<String, Object> attrs() {
        return attrs != null ? new java.util.LinkedHashMap<String, Object>(attrs)
            : java.util.Collections.<String, Object>emptyMap();
    }

    synchronized void addResends(int n) {
        resends += n;
    }

    synchronized void setResends(int n) {
        resends = n;
    }

    /**
     * @return {@code http.request.resend_count}: max(attempts, claimed keys) - 1, at least 0, plus the resends reported
     *         (a client may count its attempts itself, claim one key per attempt, or both)
     */
    synchronized int resendCount() {
        return Math.max(Math.max(attempts, claims) - 1, 0) + resends;
    }

    /** A keyed request ages out by time; a thread request only once it has ended (its claimed keys then linger). */
    @Override
    boolean expirable() {
        return key != null || isEnded();
    }

    /**
     * An ended request is held only to block a late re-begin of its keys: it gives way to a new key once it ended more
     * than {@link #REBEGIN_GRACE_NANOS} ago (such a re-begin follows the end at once).
     */
    @Override
    boolean evictable() {
        long at = endedAt.get();
        return at != 0 && System.nanoTime() - at > REBEGIN_GRACE_NANOS;
    }

    /** A keyed request is lost with its key; a collected alias ({@link HttpModule#clientAlias}) only loses itself. */
    @Override
    boolean lostWithKey() {
        return key != null && key.get() == null;
    }

    /** @return the key of a keyed request (null for a thread request, or once it was collected) */
    Object key() {
        return key != null ? key.get() : null;
    }
}
