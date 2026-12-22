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

package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ModuleLog;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.lang.ref.WeakReference;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Days until the certificates of Spring Boot SSL bundles expire (Module {@code libs/sslbundle}, Probe Group
 * {@code tls}, Boot 3.1+): the gauge {@code tls.certificate.expiry} (unit {@code d}, label {@code tls.bundle.name}, Zabbix
 * family {@code tls.expiry}).
 *
 * <ul>
 *   <li>Probe {@code SSL_BUNDLE}: on return of {@code registerBundle(String, SslBundle)} (3.1+) and
 *       {@code updateBundle(String, SslBundle)} (3.2+) of any {@code SslBundleRegistry}, only puts (name, bundle held
 *       weakly) into a map: a later update of the name replaces the bundle. Nothing is read on the application
 *       thread.</li>
 *   <li>Each collection cycle (collector thread): a bundle that was collected loses its entry and its series; a bundle
 *       not read yet is read: the earliest {@code notAfter} over all X509 certificates of
 *       {@code getStores().getKeyStore()} (every alias, whole chains, a trusted certificate entry as itself). A key
 *       store that was read is not read again, also when it holds no certificate; a bundle without a key store or with
 *       a failing read is read again after {@value #RETRY_CYCLES} cycles. The value is the whole days until then,
 *       rounded down, negative once expired. A bundle without a key store, certificates or with a failing read has no
 *       series. Trust stores are not read (CA sets carry many expired roots).</li>
 * </ul>
 */
public class SslBundleModule extends AgentModule {

    static final String GROUP = "tls";
    static final String EXPIRY = "tls.certificate.expiry";
    static final String FAMILY = "tls.expiry";
    static final String LABEL = "tls.bundle.name";

    private static final String REGISTRY = "org.springframework.boot.ssl.SslBundleRegistry";
    private static final String BUNDLE = "org.springframework.boot.ssl.SslBundle";
    private static final long DAY_MILLIS = 86_400_000L;
    /** Cycles to wait before reading a bundle again whose key store could not be read. */
    private static final int RETRY_CYCLES = 30;
    /** {@code earliestNotAfter}: no key store could be read. */
    private static final Long UNREADABLE = Long.MIN_VALUE;

    private final Dyn dyn;
    private final ModuleLog log;
    private final GaugeMetric gauge;
    private final Map<String, Entry> bundles = new ConcurrentHashMap<String, Entry>();

    // Collector thread only.
    private Set<String> exported = Collections.emptySet();
    private boolean warned;

    /** A registered bundle, weakly; {@code read}, {@code wait} (cycles before a retry), {@code notAfter} (null: none) are the collector thread's. */
    private static final class Entry {
        final WeakReference<Object> ref;
        boolean read;
        int wait;
        Long notAfter;

        Entry(Object bundle) {
            this.ref = new WeakReference<Object>(bundle);
        }
    }

    public SslBundleModule(ModuleContext ctx) {
        super(ctx);
        this.dyn = ctx.dyn();
        this.log = ctx.log();
        ProbeGroup group = ctx.group(GROUP);
        this.gauge = group.metrics().gauge(EXPIRY, "d", FAMILY, LABEL);
        if (!group.enabled()) {
            return;
        }
        group.metrics().onCollect(this::collect);
        Spy spy = ctx.spy();
        group.add(spy.instrument("SSL_BUNDLE")
            .onReturn(spy.fetchArg("NAME", 1), spy.fetchArg("BUNDLE", 2), remember())
            .include(spy.byAnyInterfaceAndMethod(0, REGISTRY, "registerBundle", "void", "java.lang.String", BUNDLE),
                spy.byAnyInterfaceAndMethod(0, REGISTRY, "updateBundle", "void", "java.lang.String", BUNDLE)));
    }

    /** Application thread: one map put. */
    private SpyProcessor remember() {
        return rec -> {
            try {
                Object name = rec.get("NAME");
                Object bundle = rec.get("BUNDLE");
                if (name instanceof String && bundle != null) {
                    bundles.put((String) name, new Entry(bundle));
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /** One collection cycle (collector thread). */
    void collect() {
        try {
            long now = System.currentTimeMillis();
            Set<String> current = new HashSet<String>();
            for (Map.Entry<String, Entry> me : bundles.entrySet()) {
                Entry e = me.getValue();
                if (e.ref.get() == null) {
                    bundles.remove(me.getKey(), e);
                    continue;
                }
                if (!e.read) {
                    if (e.wait > 0) {
                        e.wait--;
                    } else {
                        Long na = earliestNotAfter(e.ref.get());
                        if (UNREADABLE.equals(na)) {
                            // no key store, or one that cannot be read now (Boot builds a PEM key store at its first
                            // read, from files that may not be there yet): again later
                            e.wait = RETRY_CYCLES;
                        } else {
                            e.read = true;
                            e.notAfter = na;
                        }
                    }
                }
                if (e.notAfter != null) {
                    gauge.set(Math.floorDiv(e.notAfter - now, DAY_MILLIS), me.getKey());
                    current.add(me.getKey());
                }
            }
            for (String old : exported) {
                if (!current.contains(old)) {
                    gauge.remove(old);
                }
            }
            exported = current;
        } catch (Throwable e) {
            if (!warned) {
                warned = true;
                log.warn("TLS certificate expiry: a collection cycle failed: {}", e.toString());
            }
        }
    }

    /** @return the earliest {@code notAfter} (epoch milliseconds) of the bundle's key store, null (no certificate) or UNREADABLE */
    private Long earliestNotAfter(Object bundle) {
        try {
            Object ks = bundle != null ? dyn.get(bundle, "stores", "keyStore") : null;
            if (!(ks instanceof KeyStore)) {
                return UNREADABLE;
            }
            KeyStore store = (KeyStore) ks;
            Long min = null;
            for (Enumeration<String> aliases = store.aliases(); aliases.hasMoreElements(); ) {
                String alias = aliases.nextElement();
                Certificate[] chain = store.getCertificateChain(alias);
                if (chain == null || chain.length == 0) {
                    Certificate single = store.getCertificate(alias);
                    chain = single != null ? new Certificate[]{single} : new Certificate[0];
                }
                for (Certificate c : chain) {
                    if (c instanceof X509Certificate) {
                        Date d = ((X509Certificate) c).getNotAfter();
                        if (d != null) {
                            min = min == null ? d.getTime() : Math.min(min, d.getTime());
                        }
                    }
                }
            }
            return min;
        } catch (Throwable e) {
            return UNREADABLE;
        }
    }
}
