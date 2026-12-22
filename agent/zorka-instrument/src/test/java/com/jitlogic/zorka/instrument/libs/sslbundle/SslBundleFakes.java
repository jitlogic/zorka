package com.jitlogic.zorka.instrument.libs.sslbundle;

import java.math.BigInteger;
import java.security.KeyStore;
import java.security.KeyStoreSpi;
import java.security.Principal;
import java.security.Provider;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Fakes of Boot's {@code SslBundle}, its stores and a JDK {@link KeyStore} over certificates with a given expiry. */
final class SslBundleFakes {

    static final long DAY = 86_400_000L;

    private SslBundleFakes() {
    }

    /** An {@link X509Certificate} that only knows its {@code notAfter}. */
    static final class Cert extends X509Certificate {
        private final Date notAfter;

        Cert(long daysFromNow) {
            this.notAfter = new Date(System.currentTimeMillis() + daysFromNow * DAY);
        }

        @Override
        public Date getNotAfter() {
            return notAfter;
        }

        @Override
        public void checkValidity() {
        }

        @Override
        public void checkValidity(Date date) {
        }

        @Override
        public int getVersion() {
            return 3;
        }

        @Override
        public BigInteger getSerialNumber() {
            return BigInteger.ONE;
        }

        @Override
        public Principal getIssuerDN() {
            return null;
        }

        @Override
        public Principal getSubjectDN() {
            return null;
        }

        @Override
        public Date getNotBefore() {
            return new Date(0);
        }

        @Override
        public byte[] getTBSCertificate() {
            return new byte[0];
        }

        @Override
        public byte[] getSignature() {
            return new byte[0];
        }

        @Override
        public String getSigAlgName() {
            return "none";
        }

        @Override
        public String getSigAlgOID() {
            return "0";
        }

        @Override
        public byte[] getSigAlgParams() {
            return null;
        }

        @Override
        public boolean[] getIssuerUniqueID() {
            return null;
        }

        @Override
        public boolean[] getSubjectUniqueID() {
            return null;
        }

        @Override
        public boolean[] getKeyUsage() {
            return null;
        }

        @Override
        public int getBasicConstraints() {
            return -1;
        }

        @Override
        public byte[] getEncoded() {
            return new byte[0];
        }

        @Override
        public void verify(PublicKey key) {
        }

        @Override
        public void verify(PublicKey key, String sigProvider) {
        }

        @Override
        public String toString() {
            return "Cert[" + notAfter + "]";
        }

        @Override
        public PublicKey getPublicKey() {
            return null;
        }

        @Override
        public boolean hasUnsupportedCriticalExtension() {
            return false;
        }

        @Override
        public Set<String> getCriticalExtensionOIDs() {
            return null;
        }

        @Override
        public Set<String> getNonCriticalExtensionOIDs() {
            return null;
        }

        @Override
        public byte[] getExtensionValue(String oid) {
            return null;
        }
    }

    /** What the fake key store holds: aliases with chains; an alias of null chain is a trusted certificate. */
    static final class Entries {
        final Map<String, Certificate[]> chains = new LinkedHashMap<String, Certificate[]>();
        final Map<String, Certificate> single = new LinkedHashMap<String, Certificate>();
        boolean failAliases;
        boolean failChains;

        Entries chain(String alias, Certificate... chain) {
            chains.put(alias, chain);
            return this;
        }

        Entries trusted(String alias, Certificate cert) {
            single.put(alias, cert);
            return this;
        }
    }

    private static final class Spi extends KeyStoreSpi {
        private final Entries e;

        Spi(Entries e) {
            this.e = e;
        }

        @Override
        public java.security.Key engineGetKey(String alias, char[] password) {
            return null;
        }

        @Override
        public Certificate[] engineGetCertificateChain(String alias) {
            if (e.failChains) {
                throw new IllegalStateException("chains");
            }
            return e.chains.get(alias);
        }

        @Override
        public Certificate engineGetCertificate(String alias) {
            return e.single.get(alias);
        }

        @Override
        public Date engineGetCreationDate(String alias) {
            return new Date(0);
        }

        @Override
        public void engineSetKeyEntry(String alias, java.security.Key key, char[] password, Certificate[] chain) {
        }

        @Override
        public void engineSetKeyEntry(String alias, byte[] key, Certificate[] chain) {
        }

        @Override
        public void engineSetCertificateEntry(String alias, Certificate cert) {
        }

        @Override
        public void engineDeleteEntry(String alias) {
        }

        @Override
        public Enumeration<String> engineAliases() {
            if (e.failAliases) {
                throw new IllegalStateException("aliases");
            }
            java.util.List<String> all = new java.util.ArrayList<String>(e.chains.keySet());
            all.addAll(e.single.keySet());
            return Collections.enumeration(all);
        }

        @Override
        public boolean engineContainsAlias(String alias) {
            return e.chains.containsKey(alias) || e.single.containsKey(alias);
        }

        @Override
        public int engineSize() {
            return e.chains.size() + e.single.size();
        }

        @Override
        public boolean engineIsKeyEntry(String alias) {
            return e.chains.containsKey(alias);
        }

        @Override
        public boolean engineIsCertificateEntry(String alias) {
            return e.single.containsKey(alias);
        }

        @Override
        public String engineGetCertificateAlias(Certificate cert) {
            return null;
        }

        @Override
        public void engineStore(java.io.OutputStream stream, char[] password) {
        }

        @Override
        public void engineLoad(java.io.InputStream stream, char[] password) {
        }
    }

    @SuppressWarnings({"serial", "deprecation"})
    private static final class FakeProvider extends Provider {
        FakeProvider() {
            super("fake", 1.0, "fake");
        }
    }

    private static final class Store extends KeyStore {
        Store(Entries e) {
            super(new Spi(e), new FakeProvider(), "fake");
        }
    }

    /** @return a loaded key store over the entries */
    static KeyStore keyStore(Entries entries) {
        try {
            Store ks = new Store(entries);
            ks.load(null, null);
            return ks;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code SslStoreBundle}. */
    static final class Stores {
        private final Object keyStore;

        Stores(Object keyStore) {
            this.keyStore = keyStore;
        }

        public Object getKeyStore() {
            return keyStore;
        }

        public Object getTrustStore() {
            throw new AssertionError("trust stores are not read");
        }
    }

    /** {@code SslBundle}, counting the reads of its stores. */
    static final class Bundle {
        final AtomicInteger reads = new AtomicInteger();
        /** The first reads of the stores throw (a PEM key store whose classpath: location is not yet readable). */
        volatile int failFirst;
        private final Object stores;

        Bundle(Object stores) {
            this.stores = stores;
        }

        static Bundle of(Entries entries) {
            return new Bundle(new Stores(keyStore(entries)));
        }

        public Object getStores() {
            if (reads.incrementAndGet() <= failFirst) {
                throw new IllegalStateException("Unable to create key store");
            }
            return stores;
        }
    }

    static Cert cert(long days) {
        return new Cert(days);
    }
}
