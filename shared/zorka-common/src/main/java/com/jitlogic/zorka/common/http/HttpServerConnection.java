package com.jitlogic.zorka.common.http;

import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.net.Socket;

public class HttpServerConnection implements Runnable {

    private Logger log = LoggerFactory.getLogger(HttpServerConnection.class);

    /** How long and how much of the client's remaining input {@link #closeAfterResponse()} reads before closing. */
    private static final int DRAIN_TIMEOUT_MS = 1000;
    private static final int DRAIN_MAX_BYTES = 64 * 1024;
    /** The most of a response written at once, so that it shows whether the client goes on taking it. */
    private static final int WRITE_PIECE = 16 * 1024;

    private Socket socket;
    /** The TCP socket under {@link #socket}: the same object unless the connection speaks TLS. */
    private final Socket tcp;
    private HttpHandler listener;
    private HttpConfig config;
    /** Set by {@link #abort()}: failures from then on are the agent's own doing. */
    private volatile boolean aborted;
    /**
     * It is the agent's turn: the connection waits for a thread, or the handler runs, and however long that takes, it
     * is the client that waits. Otherwise the agent waits for the client.
     */
    private volatile boolean agentsTurn = true;
    /**
     * When the wait for the client began, as {@link System#nanoTime()}: when a thread took the connection, at the first
     * byte of a request, when the handler returned, and once the response was sent.
     */
    private volatile long waitingSince;
    /** As {@link #waitingSince}, or later: when the client last took a piece of a response. */
    private volatile long progressAt;

    HttpServerConnection(HttpConfig config, Socket socket, Socket tcp, HttpHandler listener) {
        this.socket = socket;
        this.tcp = tcp;
        this.listener = listener;
        this.config = config;
    }

    /**
     * Closes the connection from another thread, whatever this one is doing: a blocked read or write fails. Never
     * waits for the client, hence no TLS close_notify.
     */
    void abort() {
        aborted = true; // before the close wakes the connection's thread
        ZorkaUtil.close(tcp);
    }

    boolean isAborted() {
        return aborted;
    }

    /**
     * How long, in nanoseconds, the agent has been waiting for the client: for a request, for the rest of one, or to
     * take a response; -1 in the agent's turn.
     */
    long waitedNanos() {
        return agentsTurn ? -1 : System.nanoTime() - waitingSince;
    }

    /**
     * How long, in nanoseconds, the client has done nothing that the agent waits for: {@link #waitedNanos()}, but from
     * the last piece of a response it took; -1 in the agent's turn.
     */
    long stalledNanos() {
        return agentsTurn ? -1 : System.nanoTime() - progressAt;
    }

    /** The turn passes to the client; the wait for it begins now. */
    private void awaitClient() {
        long now = System.nanoTime();
        waitingSince = now; // first: the accept thread reads the times once it is not the agent's turn
        progressAt = now;
        agentsTurn = false;
    }

    @Override
    public void run() {
        try {
            awaitClient();
            PushbackInputStream is = new PushbackInputStream(socket.getInputStream());
            HttpDecoder d = new HttpDecoder(is, config);
            OutputStream os = new ResponseStream(socket.getOutputStream());
            HttpEncoder e = new HttpEncoder(config, "", os);

            while (true) {
                HttpMessage mi;
                try {
                    int first = is.read();
                    if (first < 0) return;
                    is.unread(first);
                    awaitClient(); // a request has begun: it has the whole time limit to arrive
                    mi = d.decode(false);
                } catch (HttpException ex) {
                    if (ex.getCause() instanceof IOException) {
                        logFailure("I/O error", ex.getCause());
                    } else {
                        // A client fault, answered to the client: not worth more than debug in the agent log.
                        log.debug("Malformed request", ex);
                        int status = ex.getStatus() >= 400 && ex.getStatus() <= 599 ? ex.getStatus() : 400;
                        String line = ex.getStatusLine();
                        // The method of the request is not known: the answer keeps its body.
                        answerAndClose(e, os, null, status, line == null || line.isEmpty() ? ex.getMessage() : ex.getMessage() + ": " + line);
                    }
                    return;
                } catch (HttpClosedException ex) {
                    return;
                } catch (RuntimeException ex) {
                    logFailure("Error decoding HTTP request", ex);
                    answerAndClose(e, os, null, 500, "Internal server error");
                    return;
                }
                if (mi == null) return;

                HttpMessage mo;
                try {
                    mo = handle(mi);
                    if (mo == null) throw new IllegalStateException("No response from the HTTP handler");
                } catch (RuntimeException ex) {
                    log.error("Error handling " + mi.getMethod() + " " + mi.getUri(), ex);
                    answerAndClose(e, os, mi.getMethod(), 500, "Internal server error");
                    return;
                }

                boolean open;
                try {
                    open = e.encode(mo, mi.keepsConnection(), mi.getMethod());
                    os.flush();
                    awaitClient();
                } catch (RuntimeException ex) {
                    // The response may be half written: nothing more to say to this client.
                    if (ex instanceof HttpException && ex.getCause() instanceof IOException) {
                        logFailure("I/O error", ex.getCause());
                    } else {
                        logFailure("Error writing HTTP response", ex);
                    }
                    return;
                }
                if (!open) {
                    closeAfterResponse();
                    return;
                }
            }
        } catch (IOException e) {
            logFailure("I/O error", e);
        } catch (HttpClosedException e) {
            // do nothing
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                logFailure("I/O error", e);
            }
        }
    }

    private HttpMessage handle(HttpMessage request) {
        agentsTurn = true;
        try {
            return listener.handle(request);
        } finally {
            awaitClient(); // for it to take the response
        }
    }

    /** Writes in pieces of {@link #WRITE_PIECE} at most and notes when the client's side has taken one. */
    private final class ResponseStream extends FilterOutputStream {

        ResponseStream(OutputStream os) {
            super(os);
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
            progressAt = System.nanoTime();
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            for (int done = 0; done < len; done += WRITE_PIECE) {
                out.write(b, off + done, Math.min(len - done, WRITE_PIECE));
                progressAt = System.nanoTime();
            }
        }
    }

    /** Logs a failure of the connection, at debug when {@link #abort()} closed it under this thread. */
    private void logFailure(String message, Throwable e) {
        if (aborted) {
            log.debug("Connection aborted: {}", message, e);
        } else {
            log.error(message, e);
        }
    }

    /**
     * Sends a plain-text error response with <code>Connection: close</code>, then closes the connection.
     *
     * @param requestMethod the method of the request answered, null if it could not be decoded
     */
    private void answerAndClose(HttpEncoder e, OutputStream os, HttpMethod requestMethod, int status, String message) {
        try {
            e.encode(HttpMessage.RESP(status, message), false, requestMethod);
            os.flush();
        } catch (IOException ex) {
            logFailure("I/O error", ex);
            return;
        } catch (HttpException ex) {
            logFailure("I/O error", ex.getCause() != null ? ex.getCause() : ex);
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
            logFailure("I/O error", e);
        }
    }
}
