package org.springframework.web.servlet.mvc.method.annotation;

import org.springframework.http.MediaType;

import java.io.IOException;

/**
 * Test stub under Spring's name: the {@code send(Object)} of the two subscribers that stream a reactive value which is
 * not SSE through a {@link ResponseBodyEmitter}, as in the real classes (the same calls from 6.0 to 7.1; the text one
 * is {@code BasicEmitterSubscriber} from 7.1 on).
 */
public class ReactiveTypeHandler {

    private static final MediaType TEXT_PLAIN = new MediaType("text", "plain");

    /** JSON lines: the element, then a newline, in two sends. */
    public static class JsonEmitterSubscriber {

        private final ResponseBodyEmitter emitter;

        public JsonEmitterSubscriber(ResponseBodyEmitter emitter) {
            this.emitter = emitter;
        }

        public void send(Object element) throws IOException {
            this.emitter.send(element, new MediaType("application", "json"));
            this.emitter.send("\n", TEXT_PLAIN);
        }
    }

    /** Text elements: one send each. */
    public static class TextEmitterSubscriber {

        private final ResponseBodyEmitter emitter;

        public TextEmitterSubscriber(ResponseBodyEmitter emitter) {
            this.emitter = emitter;
        }

        public void send(Object element) throws IOException {
            this.emitter.send(element, TEXT_PLAIN);
        }
    }
}
