package com.jitlogic.zorka.common.http;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.List;
import java.util.Map;

public class HttpServerConnection implements Runnable {

    private Logger log = LoggerFactory.getLogger(HttpServerConnection.class);

    /** How long and how much of the client's remaining input {@link #closeAfterResponse()} reads before closing. */
    private static final int DRAIN_TIMEOUT_MS = 1000;
    private static final int DRAIN_MAX_BYTES = 64 * 1024;

    private Socket socket;
    private HttpHandler listener;
    private HttpConfig config;

    public HttpServerConnection(HttpConfig config, Socket socket, HttpHandler listener) {
        this.socket = socket;
        this.listener = listener;
        this.config = config;
    }

    @Override
    public void run() {
        try {
            InputStream is = socket.getInputStream();
            HttpDecoder d = new HttpDecoder(is, config);
            OutputStream os = socket.getOutputStream();
            HttpEncoder e = new HttpEncoder(config, "", os);

            while (true) {
                HttpMessage mi;
                try {
                    mi = d.decode(false);
                } catch (HttpException ex) {
                    if (ex.getCause() instanceof IOException) {
                        log.error("I/O error", ex.getCause());
                    } else {
                        // A client fault, answered to the client: not worth more than debug in the agent log.
                        log.debug("Malformed request", ex);
                        int status = ex.getStatus() >= 400 && ex.getStatus() <= 599 ? ex.getStatus() : 400;
                        String line = ex.getStatusLine();
                        answerAndClose(e, os, status, line == null || line.isEmpty() ? ex.getMessage() : ex.getMessage() + ": " + line);
                    }
                    return;
                } catch (HttpClosedException ex) {
                    return;
                } catch (RuntimeException ex) {
                    log.error("Error decoding HTTP request", ex);
                    answerAndClose(e, os, 500, "Internal server error");
                    return;
                }
                if (mi == null) return;

                HttpMessage mo;
                try {
                    mo = listener.handle(mi);
                    if (mo == null) throw new IllegalStateException("No response from the HTTP handler");
                } catch (RuntimeException ex) {
                    log.error("Error handling " + mi.getMethod() + " " + mi.getUri(), ex);
                    answerAndClose(e, os, 500, "Internal server error");
                    return;
                }

                boolean open;
                try {
                    open = e.encode(mo, keepAliveRequested(mi));
                    os.flush();
                } catch (RuntimeException ex) {
                    // The response may be half written: nothing more to say to this client.
                    if (ex instanceof HttpException && ex.getCause() instanceof IOException) {
                        log.error("I/O error", ex.getCause());
                    } else {
                        log.error("Error writing HTTP response", ex);
                    }
                    return;
                }
                if (!open) {
                    closeAfterResponse();
                    return;
                }
            }
        } catch (IOException e) {
            log.error("I/O error", e);
        } catch (HttpClosedException e) {
            // do nothing
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                log.error("I/O error", e);
            }
        }
    }

    /** Sends a plain-text error response with <code>Connection: close</code>, then closes the connection. */
    private void answerAndClose(HttpEncoder e, OutputStream os, int status, String message) {
        try {
            e.encode(HttpMessage.RESP(status, message), false);
            os.flush();
        } catch (IOException ex) {
            log.error("I/O error", ex);
            return;
        } catch (HttpException ex) {
            log.error("I/O error", ex.getCause() != null ? ex.getCause() : ex);
            return;
        }
        closeAfterResponse();
    }

    /**
     * Closes the connection after a response, so that the client can read it to the end. The decoder may have left
     * part of the request unread, and closing a socket with unread input resets the connection: the client would get
     * "connection reset" instead of the response. So: send FIN, read what the client still sends (briefly and not
     * much), then close.
     */
    private void closeAfterResponse() {
        try {
            socket.shutdownOutput();
            socket.setSoTimeout(DRAIN_TIMEOUT_MS);
            InputStream is = socket.getInputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            for (int n = is.read(buf); n >= 0 && total < DRAIN_MAX_BYTES; n = is.read(buf)) {
                total += n;
            }
        } catch (IOException e) {
            // The client is gone or too slow; the socket is closed below either way.
        } catch (UnsupportedOperationException e) {
            // SSLSocket cannot shut down its output: just close.
        }
        try {
            socket.close();
        } catch (IOException e) {
            log.error("I/O error", e);
        }
    }

    /**
     * Whether the connection may stay open after answering the request: not if it carries <code>Connection: close</code>
     * and, for HTTP/1.0, only if it carries <code>Connection: keep-alive</code>.
     */
    private static boolean keepAliveRequested(HttpMessage req) {
        boolean keepAlive = false;
        for (Map.Entry<String, List<String>> h : req.getHeaders().entrySet()) {
            if (!HttpProtocol.H_CONNECTION.equalsIgnoreCase(h.getKey())) continue;
            for (String v : h.getValue()) {
                for (String token : v.split(",")) {
                    token = token.trim();
                    if ("close".equalsIgnoreCase(token)) return false;
                    if ("keep-alive".equalsIgnoreCase(token)) keepAlive = true;
                }
            }
        }
        return keepAlive || !HttpProtocol.HTTP_1_0.equals(req.getVersion());
    }
}
