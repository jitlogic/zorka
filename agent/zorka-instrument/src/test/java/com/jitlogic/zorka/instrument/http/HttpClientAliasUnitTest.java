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

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Client aliases: a second object (a library's per-attempt object) registered under the request of a keyed or claimed
 * key, so the keyed processors reach that request through it until it ends.
 */
public class HttpClientAliasUnitTest {

    private KeyedClientFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private TraceRecord onlyClientSpan() {
        List<TraceRecord> spans = f.clientSpans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    @Test
    public void anAliasOfAKeyedRequestNamesItsKeyUntilTheEnd() {
        f = new KeyedClientFixture(true);
        Object key = new Object(), alias = new Object();
        f.begin(key, "http://svc/a", new HashMap<String, String>());

        assertTrue(f.http.clientAlias(key, alias));
        assertSame(key, f.http.clientOwner(alias));
        assertSame("the key is its own owner", key, f.http.clientOwner(key));
        f.attempt(f.http.clientOwner(alias));
        f.attempt(f.http.clientOwner(alias));
        f.end(f.http.clientOwner(alias), 200, null);

        assertNull("nothing after the end", f.http.clientOwner(alias));
        assertNull(f.http.clientOwner(key));
        assertFalse("no alias of an ended request", f.http.clientAlias(key, new Object()));
        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void anAliasOfAClaimedKeyIsItsOwnOwnerAndReportsToTheOuterRequest() {
        f = new KeyedClientFixture(true);
        final Object key = new Object(), alias = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(key);
            assertTrue(f.http.clientAlias(key, alias));
            Object owner = f.http.clientOwner(alias);
            assertSame("a claimed alias is a claimed key", alias, owner);
            assertTrue(f.http.clientClaimed(owner));
            f.attempt(owner);
            f.attempt(owner);
            f.end(owner, 202, null);
            return null;
        }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("202", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertNull("the outer request ended", f.http.clientOwner(alias));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void unknownKeysNullsAndUnknownAliasesGiveNothing() {
        f = new KeyedClientFixture(true);
        Object key = new Object();

        assertFalse(f.http.clientAlias(new Object(), new Object()));
        assertFalse(f.http.clientAlias(null, new Object()));
        assertFalse(f.http.clientAlias(key, null));
        assertNull(f.http.clientOwner(new Object()));
        assertNull(f.http.clientOwner(null));
        f.begin(key, "http://svc/a", null);
        Object other = new Object();
        f.begin(other, "http://svc/b", null);
        assertFalse("an alias held by another request stays", f.http.clientAlias(key, other));
        assertSame(other, f.http.clientOwner(other));
    }

    @Test
    public void aliasesAreBoundedByTracerAsyncMax() {
        f = new KeyedClientFixture(true, "tracer.async.max", "2");
        Object key = new Object(), a = new Object(), b = new Object();
        f.begin(key, "http://svc/a", null);

        assertTrue(f.http.clientAlias(key, a));
        assertFalse(f.http.clientAlias(key, b));
        assertNull(f.http.clientOwner(b));
    }

    @Test
    public void aCollectedAliasLeavesTheRequestOpen() throws Exception {
        f = new KeyedClientFixture(true);
        Object key = new Object();
        Object alias = new Object();
        WeakReference<Object> ref = new WeakReference<Object>(alias);
        f.begin(key, "http://svc/a", null);
        assertTrue(f.http.clientAlias(key, alias));
        assertEquals(2, f.http.clients().size());

        alias = null;
        long end = System.currentTimeMillis() + 10000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            Thread.sleep(20);
        }
        Assume.assumeTrue("alias not collected within 10 s", ref.get() == null);
        f.http.clients().sweep();

        assertEquals("only the key", 1, f.http.clients().size());
        assertSame(key, f.http.clientOwner(key));
        f.end(key, 200, null);
        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
    }

    @Test
    public void anAttributeThroughAnAliasReachesTheOpenKeyedSpanOnly() {
        f = new KeyedClientFixture(true);
        Object key = new Object(), alias = new Object();
        f.begin(key, "http://svc/a", null);
        assertTrue(f.http.clientAlias(key, alias));

        assertTrue(f.http.setClientAttr(alias, "http.request.body.size", 42L));
        assertTrue("the key itself", f.http.setClientAttr(key, "http.request.body.media_type", "application/json"));
        assertFalse("unknown alias", f.http.setClientAttr(new Object(), "x", 1));
        assertFalse(f.http.setClientAttr(null, "x", 1));
        f.end(key, 200, null);
        assertFalse("ended request", f.http.setClientAttr(alias, "http.request.body.size", 43L));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals(42L, attrs.get("http.request.body.size"));
        assertEquals("application/json", attrs.get("http.request.body.media_type"));
    }

    @Test
    public void anAttributeThroughAnUntracedAliasIsNotRecordedButTheRequestIsOpen() {
        f = new KeyedClientFixture(true, "http.trace", "no");
        Object key = new Object(), alias = new Object();
        f.begin(key, "http://svc/a", null);
        assertTrue(f.http.clientAlias(key, alias));

        assertTrue(f.http.setClientAttr(alias, "http.request.body.size", 42L));
        f.end(key, 200, null);
        assertTrue(f.clientSpans().isEmpty());
    }

    @Test
    public void aClaimedKeyIsNoKeyedRequestForAttributes() {
        f = new KeyedClientFixture(true);
        final Object key = new Object();
        f.server(() -> f.outer(new HashMap<String, String>(), "http://svc/a", () -> {
            f.claim(key);
            assertFalse(f.http.setClientAttr(key, "http.request.body.size", 1L));
            return null;
        }));
    }
}
