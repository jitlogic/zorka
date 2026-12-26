package com.jitlogic.zorka.common.http;

import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.util.TlsContextBuilder;
import com.jitlogic.zorka.common.ZorkaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.SSLContext;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

import static com.jitlogic.zorka.common.util.ZorkaConfig.*;

public class HttpService implements ZorkaService, HttpHandler {

    private static final Logger log = LoggerFactory.getLogger(HttpService.class);

    private volatile Map<String,HttpHandler> endpoints = new ConcurrentHashMap<String, HttpHandler>();

    private HttpServer server;

    private int listenPort;
    private String listenAddr;
    private boolean tlsEnabled;


    public HttpService(String prefix, Map<String,String> config, Executor executor, MethodCallStatistics stats) {
        this(prefix, config, executor, stats, prefix + ".tls");
    }

    /** @param tlsName the name of the {@code tls} setting to show in the message about an unreadable value */
    public HttpService(String prefix, Map<String,String> config, Executor executor, MethodCallStatistics stats,
                       String tlsName) {
        listenAddr = parseStr(config.get("addr"), HttpProtocol.RE_IPV4_ADDR, "0.0.0.0",
                prefix + ".addr listen address should be in IPv4 form.");
        listenPort = parseInt(config.get("port"), 8641,
                prefix + ".port should be number.");
        tlsEnabled = parseBool(config.get("tls"), false,
                tlsName + " should be set to either 'yes' or 'no'");

        SSLContext sslContext = tlsEnabled ? TlsContextBuilder.fromMap("", config) : null;

        this.server = new HttpServer(prefix, listenAddr, listenPort, new HttpConfig(), this, executor, sslContext);
    }

    public void start() {
        server.start();
        if (server.getLocalPort() > 0) {
            log.info("{} service listening on port: {}", tlsEnabled ? "HTTPS" : "HTTP", listenPort);
        }
    }

    public synchronized void addEndpoint(String path, HttpHandler handler) {
        log.info("Adding HTTP endpoint: " + path + " -> " + handler);
        endpoints.put(path, handler);
    }

    /** Removes the endpoint of a path; requests to it get 404 again. Removing an unknown path does nothing. */
    public synchronized void removeEndpoint(String path) {
        if (endpoints.remove(path) != null) {
            log.info("Removed HTTP endpoint: " + path);
        }
    }

    public synchronized void clearEndpoints() {
        endpoints.clear();
    }

    @Override
    public void shutdown() {
        server.stop();
    }

    @Override
    public HttpMessage handle(HttpMessage message) {
        for (Map.Entry<String,HttpHandler> e : endpoints.entrySet()) {
            if (e.getKey().equals(message.getUri())) {
                return e.getValue().handle(message);
            }
        }
        return HttpMessage.RESP(404, "Page not found.");
    }
}
