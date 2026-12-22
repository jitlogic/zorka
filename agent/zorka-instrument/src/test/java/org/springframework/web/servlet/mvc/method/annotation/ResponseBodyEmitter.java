package org.springframework.web.servlet.mvc.method.annotation;

import org.springframework.http.MediaType;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Test stub under Spring's name ({@code SPRING_MVC_STREAM_*} hook {@code initialize} and {@code sendInternal} by
 * name), with the members of the real class (6.0 to 7.1) the Probes see: {@code handler}, the early sends buffered in
 * {@code earlySendAttempts} while there is none, replayed by {@code initialize} in one {@code sendInternal} call, and
 * an {@code IOException} of the handler's write propagating out of {@code sendInternal}. {@code send(Object,
 * MediaType)} (also behind {@code send(Object)}) never calls {@code sendInternal}: it writes through
 * {@code Handler.send(Object, MediaType)} or buffers into {@code earlySendAttempts} itself. As 6.2+ it takes its
 * {@code writeLock} inside the body of {@code initialize}, so another thread's send can run after {@code initialize}
 * was entered ({@code beforeLock}, set by tests through reflection, runs at that point). With
 * {@link #legacyCallGraph} it follows Spring 6.0.0 to 6.0.8 instead: {@code send(Object, MediaType)} and the replay of
 * {@code initialize} go through a private {@code sendInternal(Object, MediaType)} and there is no
 * {@code sendInternal(Set)}. The nested types are public: the instrumented stub is defined in a class loader of its own
 * and reaches them in the test class path.
 */
public class ResponseBodyEmitter {

    private Handler handler;
    private final Lock writeLock = new ReentrantLock();
    private boolean sendFailed;
    /** Test hook: runs in {@code initialize} before it takes the lock. */
    private Runnable beforeLock;
    /** Spring 6.0.0 to 6.0.8 call graph (see the class comment). */
    private boolean legacy;
    private final Set<DataWithMediaType> earlySendAttempts = new LinkedHashSet<DataWithMediaType>(8);

    public ResponseBodyEmitter() {
    }

    /** Test-only: switches to the Spring 6.0.0 to 6.0.8 call graph. */
    public void legacyCallGraph(boolean legacy) {
        this.legacy = legacy;
    }

    public boolean legacy() {
        return legacy;
    }

    void initialize(Handler handler) throws IOException {
        if (legacy) {
            synchronized (this) {
                this.handler = handler;
                try {
                    for (DataWithMediaType d : this.earlySendAttempts) {
                        sendInternal(d.getData(), (MediaType) d.getMediaType());
                    }
                } finally {
                    this.earlySendAttempts.clear();
                }
            }
            return;
        }
        if (beforeLock != null) {
            beforeLock.run();
        }
        this.writeLock.lock();
        try {
            this.handler = handler;
            try {
                sendInternal(this.earlySendAttempts);
            } finally {
                this.earlySendAttempts.clear();
            }
        } finally {
            this.writeLock.unlock();
        }
    }

    public void send(Object object) throws IOException {
        send(object, null);
    }

    public void send(Object object, MediaType mediaType) throws IOException {
        if (legacy) {
            synchronized (this) {
                sendInternal(object, mediaType);
            }
            return;
        }
        this.writeLock.lock();
        try {
            if (this.handler != null) {
                try {
                    this.handler.send(object, mediaType);
                } catch (IOException e) {
                    this.sendFailed = true;
                    throw e;
                }
            } else {
                this.earlySendAttempts.add(new DataWithMediaType(object, mediaType));
            }
        } finally {
            this.writeLock.unlock();
        }
    }

    /** 6.0.0 to 6.0.8: one part through the handler, or buffered while there is none. */
    private void sendInternal(Object object, MediaType mediaType) throws IOException {
        if (this.handler != null) {
            try {
                this.handler.send(object, mediaType);
            } catch (IOException e) {
                this.sendFailed = true;
                throw e;
            }
        } else {
            this.earlySendAttempts.add(new DataWithMediaType(object, mediaType));
        }
    }

    /** As {@code SseEmitter.send(SseEventBuilder)}: the event's parts (field text and data) in one set. */
    public void send(Set<DataWithMediaType> items) throws IOException {
        this.writeLock.lock();
        try {
            sendInternal(items);
        } finally {
            this.writeLock.unlock();
        }
    }

    private void sendInternal(Set<DataWithMediaType> items) throws IOException {
        if (items.isEmpty()) {
            return;
        }
        if (this.handler != null) {
            this.handler.send(items);
        } else {
            this.earlySendAttempts.addAll(items);
        }
    }

    /** The return value handler's writer of the emitter's data. */
    public interface Handler {
        void send(Set<DataWithMediaType> items) throws IOException;

        void send(Object data, MediaType mediaType) throws IOException;
    }

    /** One part of a send: data and its media type. */
    public static class DataWithMediaType {

        private final Object data;
        private final Object mediaType;

        public DataWithMediaType(Object data, Object mediaType) {
            this.data = data;
            this.mediaType = mediaType;
        }

        public Object getData() {
            return data;
        }

        public Object getMediaType() {
            return mediaType;
        }
    }
}
