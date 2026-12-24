package com.jitlogic.zorka.common.test.http;

import com.jitlogic.zorka.common.http.HttpService;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import javax.net.ssl.SSLContext;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A built-in HTTPS server whose TLS cannot work says so once, when it starts, and does not listen. */
public class HttpServerTlsStartUnitTest {

    @Test(timeout = 10000)
    public void tlsContextThatCannotBeUsedIsReportedOnceAtStart() throws Exception {
        Map<String, String> config = new HashMap<String, String>();
        config.put("addr", "127.0.0.1");
        config.put("tls", "yes");
        int port;
        try (ServerSocket s = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
            port = s.getLocalPort();
        }
        config.put("port", String.valueOf(port));

        ExecutorService executor = Executors.newSingleThreadExecutor();
        SSLContext defaultContext = SSLContext.getDefault();
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
        HttpService service = null;
        try {
            // without a keystore the server takes the default context: here one never initialised, as after a failed
            // init()
            SSLContext.setDefault(SSLContext.getInstance("TLS"));
            service = new HttpService("https", config, executor, new MethodCallStatistics());
            service.start();

            // nothing listens: the port is free
            new ServerSocket(port, 0, InetAddress.getByName("127.0.0.1")).close();
            List<MemoryTrapper.TrapperMessage> errors = new ArrayList<MemoryTrapper.TrapperMessage>();
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (m.getLogLevel() == ZorkaLogLevel.ERROR) {
                    errors.add(m);
                } else {
                    assertTrue("claims to listen: " + m, !String.valueOf(m).contains("listening"));
                }
            }
            assertEquals("errors logged: " + errors, 1, errors.size());
        } finally {
            SSLContext.setDefault(defaultContext);
            if (service != null) {
                service.shutdown();
            }
            executor.shutdownNow();
            trapper.drain();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }
}
