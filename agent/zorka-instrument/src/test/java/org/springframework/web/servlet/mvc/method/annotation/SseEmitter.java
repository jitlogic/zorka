package org.springframework.web.servlet.mvc.method.annotation;

import org.springframework.http.MediaType;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Test stub under Spring's name: as the real one, {@code send(Object, MediaType)} sends one event through
 * {@code send(SseEventBuilder)}; that sends the event's parts in one {@code send(Set)} (6.0.14 on), or, in the
 * {@linkplain ResponseBodyEmitter#legacyCallGraph legacy call graph} (6.0.0 to 6.0.8), one
 * {@code ResponseBodyEmitter.send(Object, MediaType)} per part while holding the emitter's monitor.
 */
public class SseEmitter extends ResponseBodyEmitter {

    public static SseEventBuilder event() {
        return new DefaultSseEventBuilder();
    }

    @Override
    public void send(Object object, MediaType mediaType) throws IOException {
        send(event().data(object, mediaType));
    }

    public void send(SseEventBuilder builder) throws IOException {
        Set<DataWithMediaType> dataToSend = builder.build();
        if (legacy()) {
            synchronized (this) {
                for (DataWithMediaType entry : dataToSend) {
                    super.send(entry.getData(), (MediaType) entry.getMediaType());
                }
            }
        } else {
            send(dataToSend);
        }
    }

    /** The builder of one event. */
    public interface SseEventBuilder {
        SseEventBuilder id(String id);

        SseEventBuilder data(Object object, MediaType mediaType);

        Set<DataWithMediaType> build();
    }

    /** As the real one: field text accumulated, each data object a part of its own, then the blank line. */
    public static class DefaultSseEventBuilder implements SseEventBuilder {

        private final Set<DataWithMediaType> dataToSend = new LinkedHashSet<DataWithMediaType>(4);
        private StringBuilder sb;

        @Override
        public SseEventBuilder id(String id) {
            append("id:").append(id).append('\n');
            return this;
        }

        @Override
        public SseEventBuilder data(Object object, MediaType mediaType) {
            append("data:");
            saveAppendedText();
            this.dataToSend.add(new DataWithMediaType(object, mediaType));
            append('\n');
            return this;
        }

        private StringBuilder append(Object text) {
            if (this.sb == null) {
                this.sb = new StringBuilder();
            }
            this.sb.append(text);
            return this.sb;
        }

        private void saveAppendedText() {
            if (this.sb != null) {
                this.dataToSend.add(new DataWithMediaType(this.sb.toString(), null));
                this.sb = null;
            }
        }

        @Override
        public Set<DataWithMediaType> build() {
            if ((this.sb == null || this.sb.length() == 0) && this.dataToSend.isEmpty()) {
                return java.util.Collections.emptySet();
            }
            append('\n');
            saveAppendedText();
            return this.dataToSend;
        }
    }
}
