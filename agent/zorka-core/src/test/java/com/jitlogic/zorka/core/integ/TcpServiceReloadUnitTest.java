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

package com.jitlogic.zorka.core.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.fail;

/**
 * A reload ({@code shutdown()} then {@code restart()} on the same object) listens as a fresh start with the current
 * settings would.
 */
public class TcpServiceReloadUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final ThreadPoolExecutor executor = (ThreadPoolExecutor) Executors.newCachedThreadPool();

    private final Properties props = new Properties();

    private TcpService service;

    private File keystore;

    private SSLContext trust;

    /** Names whose resolution the test controls: the address to give, or null for a name that does not resolve. */
    private final Map<String, String> names = new HashMap<String, String>();

    private Runnable whileTlsSettingsAreRead;

    private final MemoryTrapper trapper = new MemoryTrapper();

    private ZorkaTrapper oldTrapper;

    @Before
    public void setUp() throws Exception {
        keystore = new File(tmp.getRoot(), "keystore.jks");
        Process keytool = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/keytool").getPath(),
                "-genkeypair", "-keystore", keystore.getPath(), "-storetype", "jks", "-storepass", "changeit",
                "-keypass", "changeit", "-keyalg", "RSA", "-keysize", "2048", "-alias", "zorka",
                "-dname", "CN=localhost", "-validity", "2").inheritIO().start();
        assertEquals("keytool", 0, keytool.waitFor());

        KeyStore ks = KeyStore.getInstance("jks");
        try (InputStream is = new FileInputStream(keystore)) {
            ks.load(is, "changeit".toCharArray());
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        trust = SSLContext.getInstance("TLS");
        trust.init(null, tmf.getTrustManagers(), null);

        props.setProperty("reload.listen.addr", "127.0.0.1");
        props.setProperty("reload.listen.port", "0");
        props.setProperty("reload.server.addr", "127.0.0.1");
        props.setProperty("reload.tls.keystore", keystore.getPath());
        ZorkaConfig config = new ZorkaConfig(props) {
            @Override
            public Map<String, String> mapCfg(String key, String... defVals) {
                Runnable hook = whileTlsSettingsAreRead;
                whileTlsSettingsAreRead = null;
                if (hook != null) {
                    hook.run();
                }
                return super.mapCfg(key, defVals);
            }
        };
        service = new TcpService(config, executor, new GreetingSessions(), "reload", "127.0.0.1", 10055, 10000) {
            @Override
            InetAddress resolve(String host) throws UnknownHostException {
                if (names.containsKey(host)) {
                    if (names.get(host) == null) {
                        throw new UnknownHostException(host);
                    }
                    return InetAddress.getByName(names.get(host));
                }
                return super.resolve(host);
            }
        };

        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
    }

    @After
    public void tearDown() {
        service.stop();
        executor.shutdownNow();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    @Test(timeout = 30000)
    public void tlsTurnedOffOnAndOffAgain() throws Exception {
        reload("yes");
        assertEquals("TLS client, TLS on", '!', greeting(true));
        assertNotEquals("plain client, TLS on", '!', greeting(false));

        reload("no");
        assertEquals("plain client after TLS turned off", '!', greeting(false));

        reload("yes");
        assertEquals("TLS client after TLS turned on again", '!', greeting(true));
        assertNotEquals("plain client after TLS turned on again", '!', greeting(false));

        props.remove("reload.tls");
        reload(null);
        assertEquals("plain client after the TLS setting was removed", '!', greeting(false));
    }

    @Test(timeout = 30000)
    public void tlsSettingsThatGiveNoContextLeaveThePortInPlainText() throws Exception {
        reload("yes");
        assertEquals("TLS client, TLS on", '!', greeting(true));

        // Without the JSSE provider there is no "TLS" context to be had, so TlsContextBuilder returns null.
        Provider jsse = Security.getProvider("SunJSSE");
        int position = Arrays.asList(Security.getProviders()).indexOf(jsse) + 1;
        Security.removeProvider(jsse.getName());
        try {
            reload("yes");
        } finally {
            Security.insertProviderAt(jsse, position);
        }

        assertEquals("plain client, as after a start with these settings", '!', greeting(false));
    }

    @Test(timeout = 30000)
    public void startWhileAnotherReloadReadsTheTlsSettingsKeepsTls() throws Exception {
        reload("yes");
        service.shutdown();
        // as when two reloads run at once: one of them opens the port while the other is still in setup()
        whileTlsSettingsAreRead = new Runnable() {
            @Override
            public void run() {
                service.start();
            }
        };
        service.restart();

        assertEquals("TLS client", '!', greeting(true));
        assertNotEquals("plain client", '!', greeting(false));
    }

    @Test(timeout = 30000)
    public void listenAddressThatDoesNotResolveKeepsThePreviousOne() throws Exception {
        reload("no");

        props.setProperty("reload.listen.addr", "no-such-host.invalid");
        reload("no");

        assertEquals("still served on the previous address", '!', greeting(false));
        try (Socket other = new Socket("127.0.0.2", service.localPort())) {
            fail("listens on more than the previous address");
        } catch (IOException e) {
            // refused: not every address
        }
        assertLogged("reload.listen.addr", "'no-such-host.invalid'", "keeping the previous listen address /127.0.0.1");
    }

    @Test(timeout = 30000)
    public void allowedNameThatStopsResolvingKeepsItsAddress() throws Exception {
        props.setProperty("reload.server.addr", "zbx.test, 127.0.0.2");
        names.put("zbx.test", "127.0.0.3");
        reload("no");

        names.put("zbx.test", null);
        reload("no");

        assertAllowed("127.0.0.3", "127.0.0.2");
        assertLogged("'zbx.test'", "reload.server.addr", "keeping its previous address /127.0.0.3");

        reload("no");
        assertAllowed("127.0.0.3", "127.0.0.2");

        names.put("zbx.test", "127.0.0.4");
        reload("no");
        assertAllowed("127.0.0.4", "127.0.0.2");
    }

    @Test(timeout = 30000)
    public void allowedEntryTakenOutLosesAccessWhileAnotherNameDoesNotResolve() throws Exception {
        props.setProperty("reload.server.addr", "zbx.test, 127.0.0.2");
        names.put("zbx.test", "127.0.0.3");
        reload("no");

        names.put("zbx.test", null);
        props.setProperty("reload.server.addr", "zbx.test");
        reload("no");
        assertAllowed("127.0.0.3");

        names.put("other.test", null);
        props.setProperty("reload.server.addr", "other.test");
        reload("no");
        assertAllowed();

        // taken out and put back while it does not resolve: there is no address to keep any more
        props.setProperty("reload.server.addr", "zbx.test");
        reload("no");
        assertAllowed();
    }

    private void assertAllowed(String... addrs) throws UnknownHostException {
        List<InetAddress> expected = new ArrayList<InetAddress>();
        for (String addr : addrs) {
            expected.add(InetAddress.getByName(addr));
        }
        assertEquals("allowed addresses", expected, service.allowedAddrs());
    }

    /** Fails when no error message so far holds all the parts. */
    private void assertLogged(String... parts) {
        List<String> errors = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == ZorkaLogLevel.ERROR) {
                boolean all = true;
                for (String part : parts) {
                    all &= m.getMsg().contains(part);
                }
                if (all) {
                    return;
                }
                errors.add(m.getMsg());
            }
        }
        fail("no error with " + Arrays.toString(parts) + " in " + errors);
    }

    private void reload(String tls) {
        if (tls != null) {
            props.setProperty("reload.tls", tls);
        }
        service.shutdown();
        service.restart();
    }

    /** The byte the listener sends to a new connection, or -1 when the client cannot read it. */
    private int greeting(boolean tls) throws IOException {
        try (Socket client = tls
                ? trust.getSocketFactory().createSocket("127.0.0.1", service.localPort())
                : new Socket("127.0.0.1", service.localPort())) {
            client.setSoTimeout(2000);
            return client.getInputStream().read();
        } catch (IOException e) {
            return -1;
        }
    }

    /** Sessions that send one byte and close the connection. */
    private static class GreetingSessions implements TcpSessionFactory {
        @Override
        public Runnable getSession(final Socket socket, Runnable received) {
            return new Runnable() {
                @Override
                public void run() {
                    try (Socket s = socket) {
                        s.getOutputStream().write('!');
                        s.getOutputStream().flush();
                    } catch (IOException e) {
                        // a client that does not speak the listener's protocol
                    }
                }
            };
        }
    }
}
