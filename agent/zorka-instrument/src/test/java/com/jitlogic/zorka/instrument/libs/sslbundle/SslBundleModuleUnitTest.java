package com.jitlogic.zorka.instrument.libs.sslbundle;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.libs.sslbundle.SslBundleFakes.Bundle;
import com.jitlogic.zorka.instrument.libs.sslbundle.SslBundleFakes.Entries;
import com.jitlogic.zorka.instrument.test.support.GaugeScrape;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.jitlogic.zorka.instrument.libs.sslbundle.SslBundleFakes.cert;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.containing;
import static com.jitlogic.zorka.instrument.test.support.GaugeScrape.sample;
import static org.junit.Assert.*;

/**
 * {@code tls.certificate.expiry} of {@code libs/sslbundle}: the registry Probe only remembers the bundle; the earliest
 * {@code notAfter} of its key store is read on the collector thread and exported in days, rounded down.
 */
public class SslBundleModuleUnitTest {

    private final GaugeScrape scrape = new GaugeScrape();
    private InstrumentFixture f;

    @After
    public void tearDown() throws Exception {
        if (f != null) {
            f.close();
        }
        scrape.close();
    }

    private void start(String... props) {
        InstrumentFixture.Builder b = GaugeScrape.props(InstrumentFixture.builder().tracer(true)
            .modules("libs/sslbundle", "metrics"));
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        f = b.start();
        scrape.attach(f);
    }

    /**
     * The bundles this test registers. The Module holds a registered bundle weakly; a real registry holds its bundles
     * strongly, so {@link #registered} holds them here too.
     */
    private final List<Object> registry = new ArrayList<Object>();

    /** {@code registerBundle} or {@code updateBundle} returned; the test keeps the bundle, as a registry does. */
    private void registered(Object name, Object bundle) {
        registry.add(bundle);
        registeredWeakly(name, bundle);
    }

    /** As {@link #registered}, but the test keeps no reference: the bundle may be collected (for {@code aCollectedBundleLosesItsSeries} only). */
    private void registeredWeakly(Object name, Object bundle) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("NAME", name);
        rec.put("BUNDLE", bundle);
        f.run("SSL_BUNDLE", rec, Spy.ON_RETURN);
    }

    /** Cycles before a bundle whose key store could not be read is read again ({@code SslBundleModule.RETRY_CYCLES}). */
    private static final int RETRY_CYCLES = 30;
    private static final String LABEL = "tls_bundle_name=\"";

    private double days(String name) {
        return sample(scrape.scrape(), "tls_certificate_expiry_days", LABEL + name + "\"");
    }

    private static void assertDays(String msg, int expected, double actual) {
        assertTrue(msg + ": " + actual, actual == expected || actual == expected - 1);
    }

    @Test
    public void theEarliestNotAfterOverAllAliasesAndWholeChainsIsExportedInDays() {
        start();
        Bundle b = Bundle.of(new Entries().chain("server", cert(400), cert(30)).chain("other", cert(90)));
        registered("web", b);
        scrape.cycle();

        assertDays("prometheus", 30, days("web"));
        assertDays("zabbix", 30, ((Number) f.zabbix("tls.expiry.value[web]")).intValue());
        assertTrue(String.valueOf(f.zabbix("tls.expiry.discovery")).contains("\"web\""));
    }

    @Test
    public void aTrustedCertificateEntryCountsAndTheTrustStoreIsNeverRead() {
        start();
        registered("web", Bundle.of(new Entries().trusted("ca", cert(12))));
        scrape.cycle();

        assertDays("trusted entry", 12, days("web"));
    }

    @Test
    public void anExpiredCertificateIsNegative() {
        start();
        registered("web", Bundle.of(new Entries().chain("server", cert(-3))));
        scrape.cycle();

        assertTrue(days("web") <= -3);
    }

    @Test
    public void updateBundleReplacesTheBundleOfTheName() {
        start();
        registered("web", Bundle.of(new Entries().chain("server", cert(30))));
        scrape.cycle();
        assertDays("first", 30, days("web"));

        registered("web", Bundle.of(new Entries().chain("server", cert(10))));
        scrape.cycle();

        assertDays("after the update", 10, days("web"));
        assertEquals(1, containing(scrape.scrape(), "tls_certificate_expiry_days{").size());
    }

    @Test
    public void anUpdateToABundleWithoutCertificatesRemovesTheSeries() {
        start();
        registered("web", Bundle.of(new Entries().chain("server", cert(30))));
        scrape.cycle();
        registered("web", Bundle.of(new Entries()));
        scrape.cycle();

        assertTrue(containing(scrape.scrape(), "tls_certificate_expiry_days").isEmpty());
    }

    @Test
    public void bundlesWithoutAUsableKeyStoreLeaveNoSeries() {
        start();
        Entries failingAliases = new Entries().chain("a", cert(5));
        failingAliases.failAliases = true;
        Entries failingChains = new Entries().chain("a", cert(5));
        failingChains.failChains = true;
        registered("none", new Bundle(new SslBundleFakes.Stores(null)));
        registered("no-stores", new Bundle(null));
        registered("not-a-key-store", new Bundle(new SslBundleFakes.Stores("a string")));
        registered("aliases", Bundle.of(failingAliases));
        registered("chains", Bundle.of(failingChains));
        registered("empty", Bundle.of(new Entries()));
        registered("sound", Bundle.of(new Entries().chain("a", cert(20))));
        scrape.cycle();
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertEquals(text.toString(), 1, containing(text, "tls_certificate_expiry_days{").size());
        assertDays("sound", 20, days("sound"));
    }

    @Test
    public void aBundleIsReadOnceAndNotOnTheApplicationThread() {
        start();
        Bundle b = Bundle.of(new Entries().chain("a", cert(20)));
        registered("web", b);
        assertEquals("the registry call only remembers the bundle", 0, b.reads.get());

        scrape.cycle();
        scrape.cycle();
        scrape.cycle();

        assertEquals("read at the first collection, cached after", 1, b.reads.get());
        assertDays("value", 20, days("web"));
    }

    @Test
    public void aBundleWhoseKeyStoreCannotBeReadYetIsReadAgainAfterSomeCyclesNotEveryCycle() {
        // Boot builds a PEM key store at its first read, from files that may not be there yet: the first read fails.
        start();
        Bundle b = Bundle.of(new Entries().chain("a", cert(20)));
        b.failFirst = 1;
        registered("web", b);

        scrape.cycle();
        assertEquals("first read", 1, b.reads.get());
        for (int i = 0; i < RETRY_CYCLES; i++) {
            scrape.cycle();
        }
        assertEquals("not read while waiting", 1, b.reads.get());
        assertEquals(0, containing(scrape.scrape(), "tls_certificate_expiry_days{").size());

        scrape.cycle();
        assertEquals("read again", 2, b.reads.get());
        assertDays("value", 20, days("web"));
        scrape.cycle();
        scrape.cycle();
        assertEquals("then cached", 2, b.reads.get());
    }

    @Test
    public void aCollectedBundleLosesItsSeries() {
        start();
        Object[] held = {Bundle.of(new Entries().chain("a", cert(10)))};
        registeredWeakly("gone", held[0]);
        WeakReference<Object> ref = new WeakReference<Object>(held[0]);
        Bundle kept = Bundle.of(new Entries().chain("a", cert(20)));
        registered("kept", kept);
        scrape.cycle();
        assertEquals(2, containing(scrape.scrape(), "tls_certificate_expiry_days{").size());
        held[0] = null;

        long end = System.currentTimeMillis() + 10_000;
        while (ref.get() != null && System.currentTimeMillis() < end) {
            System.gc();
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        Assume.assumeTrue("bundle not collected within 10 s", ref.get() == null);
        scrape.cycle();

        List<String> text = scrape.scrape();
        assertEquals(text.toString(), 1, containing(text, "tls_certificate_expiry_days{").size());
        assertDays("kept", 20, days("kept"));
        assertEquals("the registry holds the bundle of a live application", 1, kept.reads.get());
    }

    @Test
    public void withTheTlsGroupOffThereIsNoProbeAndNoGauge() {
        start("tls.instrument", "no");

        assertNull(f.sdefs().get("SSL_BUNDLE"));
        scrape.cycle();
        assertTrue(containing(scrape.scrape(), "tls_").isEmpty());
        for (String k : f.agent().getZabbixKeyRegistry().names()) {
            assertFalse(k, k.startsWith("tls."));
        }
    }
}
