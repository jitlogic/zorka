package com.jitlogic.zorka.instrument.libs.sslbundle;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.libs.sslbundle.SslBundleFakes.Bundle;
import com.jitlogic.zorka.instrument.libs.sslbundle.SslBundleFakes.Entries;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.instrument.libs.sslbundle.SslBundleFakes.cert;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * Hostile names, bundles, stores, key stores, aliases and certificates never reach the registry call and never stop
 * a collection cycle: a sound bundle beside them still exports. The fault-injection kit
 * ({@code FaultInjectionUnitTest}) pushes the hostile values through the {@code SSL_BUNDLE} chain.
 */
public class SslBundleFaultUnitTest {

    private final GaugeScrape scrape = new GaugeScrape();
    private InstrumentFixture f;
    /**
     * The bundles this test registers. The Module holds a registered bundle weakly; a real registry holds its bundles
     * strongly, so this test does too, or a GC before the first collection cycle would drop the series.
     */
    private final List<Object> registry = new ArrayList<Object>();

    @After
    public void tearDown() throws Exception {
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    private void registered(Object name, Object bundle) {
        registry.add(bundle);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("NAME", name);
        rec.put("BUNDLE", bundle);
        assertNotNull(f.run("SSL_BUNDLE", rec, Spy.ON_RETURN));
    }

    /** A bundle whose every getter throws. */
    public static class ThrowingBundle {
        public Object getStores() {
            throw new IllegalStateException("stores");
        }
    }

    /** Stores whose key store getter throws. */
    public static class ThrowingStores {
        public Object getKeyStore() {
            throw new IllegalStateException("key store");
        }
    }

    @Test
    public void hostileValuesLeaveTheRegistryCallAndTheCycleAlone() {
        f = GaugeScrape.props(InstrumentFixture.builder().tracer(true).modules("libs/sslbundle", "metrics")).start();
        scrape.attach(f);

        for (Map.Entry<String, Object> v : FaultValues.values(null, new java.util.ArrayList<String>()).entrySet()) {
            registered(v.getValue(), v.getValue());
            registered("name-" + v.getKey(), v.getValue());
            registered(v.getValue(), Bundle.of(new Entries().chain("a", cert(40))));
        }
        registered("throwing", new ThrowingBundle());
        registered("throwing-stores", new Bundle(new ThrowingStores()));
        registered("hostile-stores", new Bundle(FaultValues.hostileMap()));
        registered("hostile-key-store", new Bundle(new SslBundleFakes.Stores(FaultValues.hostileList())));
        Entries failing = new Entries().chain("a", cert(5));
        failing.failAliases = true;
        registered("failing", Bundle.of(failing));
        registered("sound", Bundle.of(new Entries().chain("a", cert(20))));

        // A GC between the registrations and the first cycle must not drop a series: with the holds above it cannot.
        // It runs in every execution, so a lost hold fails here at once, not on the rare run where a GC happens to land.
        System.gc();
        scrape.cycle();
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertEquals(text.toString(), 1, containing(text, "tls_bundle_name=\"sound\"").size());
    }
}
