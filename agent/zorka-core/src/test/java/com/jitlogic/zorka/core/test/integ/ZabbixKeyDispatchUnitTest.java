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

package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyException;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.ZabbixKeyTestModules;
import com.jitlogic.zorka.core.test.integ.support.ZabbixKeyTestObjects;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Dispatch of Zabbix requests to keys: routing, errors, timeout; and the wiring in the agent. */
public class ZabbixKeyDispatchUnitTest extends ZorkaFixture {

    /** Records what the callback gets. */
    static class Rec implements ZorkaCallback {
        final List<Object> results = new ArrayList<Object>();
        final List<Throwable> errors = new ArrayList<Throwable>();

        @Override
        public void handleResult(Object rslt) {
            results.add(rslt);
        }

        @Override
        public void handleError(Throwable e) {
            errors.add(e);
        }
    }

    /** Records what the fallback gets. */
    static class FallbackRec implements ZabbixKeyDispatcher.Fallback {
        final List<String> requests = new ArrayList<String>();

        @Override
        public void exec(String request, ZorkaCallback callback) {
            requests.add(request);
            callback.handleResult("fallback:" + request);
        }
    }

    private ExecutorService main;
    private ZabbixKeyRegistry registry;

    public ZabbixKeyDispatchUnitTest() {
        configProperties.setProperty("modules", "keymod");
        configProperties.setProperty("zabbix", "no");
    }

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(ZabbixKeyTestModules.CATALOG);
    }

    @Before
    public void setUp() {
        main = Executors.newSingleThreadExecutor();
        registry = new ZabbixKeyRegistry();
        registry.registerCore(new ZabbixKeyTestObjects.Sample());
    }

    @After
    public void tearDown() {
        main.shutdownNow();
    }

    private ZabbixKeyDispatcher dispatcher(String prefix, ZabbixKeyDispatcher.Fallback fb) {
        return new ZabbixKeyDispatcher(registry, prefix, Runnable::run, main, 100, fb);
    }

    private static Rec dispatch(ZabbixKeyDispatcher d, String request) {
        Rec rec = new Rec();
        d.dispatch(request, rec);
        return rec;
    }

    @Test
    public void testKnownKeyReturnsValueWithoutFallback() {
        FallbackRec fb = new FallbackRec();
        Rec rec = dispatch(dispatcher(null, fb), "t.two[abc,5]");

        assertEquals(Collections.<Object>singletonList("abc/5"), rec.results);
        assertTrue(rec.errors.isEmpty());
        assertTrue(fb.requests.isEmpty());
    }

    @Test
    public void testKeyNameWithDoubleUnderscore() {
        Rec rec = dispatch(dispatcher(null, null), "t__str[x]");
        assertEquals(Collections.<Object>singletonList("str:x"), rec.results);
    }

    @Test
    public void testUnknownKeyWithoutFallback() {
        Rec rec = dispatch(dispatcher(null, null), "nosuch.key[1]");

        assertTrue(rec.results.isEmpty());
        assertEquals(1, rec.errors.size());
        assertTrue(rec.errors.get(0) instanceof ZabbixKeyException);
        assertEquals("unknown key", rec.errors.get(0).getMessage());
    }

    @Test
    public void testUnknownKeyGoesToFallbackWithRawRequest() {
        FallbackRec fb = new FallbackRec();
        Rec rec = dispatch(dispatcher(null, fb), "nosuch__key[1, \"a\"]");

        assertEquals(Collections.singletonList("nosuch__key[1, \"a\"]"), fb.requests);
        assertEquals(Collections.<Object>singletonList("fallback:nosuch__key[1, \"a\"]"), rec.results);
    }

    @Test
    public void testSyntaxErrorGoesToFallbackOrFails() {
        FallbackRec fb = new FallbackRec();
        dispatch(dispatcher(null, fb), "t.str[abc");
        assertEquals(Collections.singletonList("t.str[abc"), fb.requests);

        Rec rec = dispatch(dispatcher(null, null), "t.str[abc");
        assertEquals("invalid key syntax", rec.errors.get(0).getMessage());
    }

    @Test
    public void testPrefixRejectedRequest() {
        FallbackRec fb = new FallbackRec();
        ZabbixKeyDispatcher d = dispatcher("test", fb);

        Rec rec = dispatch(d, "t.str[test2,abc]");
        assertEquals(Collections.<Object>singletonList(null), rec.results);
        assertTrue(fb.requests.isEmpty());
        assertFalse(d.accepts("t.str[test2,abc]"));
        assertFalse(d.accepts("t.str"));

        assertTrue(d.accepts("t.str[test,abc]"));
        assertEquals(Collections.<Object>singletonList("str:abc"), dispatch(d, "t.str[test,abc]").results);
        assertEquals(Collections.<Object>singletonList("str:abc"), dispatch(d, "t.str[*,abc]").results);
    }

    @Test
    public void testAccepts() {
        assertTrue(dispatcher(null, null).accepts("nosuch.key[1]"));
        assertFalse(dispatcher(null, null).accepts("t.str[abc"));
        assertTrue(dispatcher(null, new FallbackRec()).accepts("t.str[abc"));
    }

    @Test
    public void testWrongArguments() {
        Rec rec = dispatch(dispatcher(null, new FallbackRec()), "t.two[abc]");
        assertEquals("wrong number of arguments", rec.errors.get(0).getMessage());

        rec = dispatch(dispatcher(null, null), "t.two[abc,x]");
        assertEquals("invalid argument 2: int expected", rec.errors.get(0).getMessage());
    }

    @Test
    public void testThrowingKeyReportsItsCause() {
        long e0 = AgentDiagnostics.get(AgentDiagnostics.AGENT_ERRORS);
        Rec rec = dispatch(dispatcher(null, null), "t.fail");

        assertEquals(1, rec.errors.size());
        assertTrue(rec.errors.get(0) instanceof IllegalStateException);
        assertEquals("boom", rec.errors.get(0).getMessage());
        assertEquals(e0 + 1, AgentDiagnostics.get(AgentDiagnostics.AGENT_ERRORS));
    }

    @Test
    public void testSlowKeyTimesOut() {
        Rec rec = dispatch(dispatcher(null, null), "t.slow");

        assertTrue(rec.results.isEmpty());
        assertEquals(1, rec.errors.size());
        assertTrue(rec.errors.get(0) instanceof java.util.concurrent.TimeoutException);
    }

    @Test
    public void testNullResultIsPassedAsNull() {
        Rec rec = dispatch(dispatcher(null, null), "t.null");
        assertEquals(Collections.<Object>singletonList(null), rec.results);
    }

    @Test
    public void testCountersAreIncremented() {
        long r0 = AgentDiagnostics.get(AgentDiagnostics.AGENT_REQUESTS);
        dispatch(dispatcher(null, null), "t.none");
        assertEquals(r0 + 1, AgentDiagnostics.get(AgentDiagnostics.AGENT_REQUESTS));
    }

    // Agent part

    private ZabbixKeyDispatcher agentDispatcher() {
        return new ZabbixKeyDispatcher(agentInstance.getZabbixKeyRegistry(), null, Runnable::run, main, 1000, null);
    }

    @Test
    public void testCoreKeyAnsweredByZorkaLib() {
        Rec rec = dispatch(agentDispatcher(), "zorka.version[]");

        assertTrue(rec.errors.isEmpty());
        assertEquals(Collections.<Object>singletonList(zorka.version()), rec.results);
    }

    @Test
    public void testModuleKeyOfCreatedModule() {
        Rec rec = dispatch(agentDispatcher(), "km.hello[world]");
        assertEquals(Collections.<Object>singletonList("hello world"), rec.results);
    }

    @Test
    public void testKeyOfCatalogModuleThatIsNotCreatedIsUnknownAndStaysNotCreated() {
        Rec rec = dispatch(agentDispatcher(), "lazy.key");

        assertEquals("unknown key", rec.errors.get(0).getMessage());
        assertNull(agentInstance.getModuleManager().registry().get("lazy"));
    }

    @Test
    public void testKeysOfModulesNoLongerCreatedAreUnknownAfterReload() {
        assertNotNull(agentInstance.getZabbixKeyRegistry().lookup("km.hello"));

        configProperties.setProperty("modules", "lazy");
        agentInstance.reload();

        assertNull(agentInstance.getZabbixKeyRegistry().lookup("km.hello"));
        assertNotNull(agentInstance.getZabbixKeyRegistry().lookup("lazy.key"));
        assertNotNull(agentInstance.getZabbixKeyRegistry().lookup("zorka.version"));
        assertEquals("unknown key", dispatch(agentDispatcher(), "km.hello[x]").errors.get(0).getMessage());
    }

    // Production dispatcher of the agent, with the BSH fallback

    /** Waits for the (asynchronous) answer of the BSH fallback. */
    static class LatchRec extends Rec {
        final CountDownLatch done = new CountDownLatch(1);

        @Override
        public void handleResult(Object rslt) {
            super.handleResult(rslt);
            done.countDown();
        }

        @Override
        public void handleError(Throwable e) {
            super.handleError(e);
            done.countDown();
        }
    }

    private LatchRec agentDispatch(String request) throws Exception {
        LatchRec rec = new LatchRec();
        agentInstance.getZabbixKeyDispatcher().dispatch(request, rec);
        assertTrue("no answer for " + request, rec.done.await(10, TimeUnit.SECONDS));
        return rec;
    }

    @Test
    public void testRequestOnlyBshKnowsIsAnsweredByBshFallback() throws Exception {
        assertNull(agentInstance.getZabbixKeyRegistry().lookup("zorka.getHostname"));

        LatchRec rec = agentDispatch("zorka.getHostname[]");

        assertTrue(String.valueOf(rec.errors), rec.errors.isEmpty());
        assertEquals(Collections.<Object>singletonList(zorka.getHostname()), rec.results);
    }

    @Test
    public void testAllowRefusalOfNonKeyFunctionGoesToHandleError() throws Exception {
        zorka.allow("zorka.jmx");

        LatchRec rec = agentDispatch("zorka.getHostname[]");

        assertTrue(rec.results.isEmpty());
        assertEquals(1, rec.errors.size());
        assertTrue(rec.errors.get(0).getMessage(), rec.errors.get(0).getMessage().contains("zorka.getHostname"));
        assertTrue(rec.errors.get(0).getMessage(), rec.errors.get(0).getMessage().contains("not allowed"));
    }

    @Test
    public void testCoreKeyStillAnswersWhileAllowIsSet() throws Exception {
        zorka.allow("zorka.jmx");

        LatchRec rec = agentDispatch("zorka.version[]");

        assertTrue(rec.errors.isEmpty());
        assertEquals(Collections.<Object>singletonList(zorka.version()), rec.results);
    }
}
