package com.example.mvcstream;

import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.ReactiveTypeHandler;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * MVC emitter scenarios run inside a class loader that also instruments {@code SseEmitter} together with its
 * {@code ResponseBodyEmitter} (the fixture's single-class loader cannot): SSE events and sends of a collection on the
 * Spring 6.0.14+ call graph and on the 6.0.0 to 6.0.8 one ({@code legacy}). Test code reaches them only through JDK
 * types.
 */
public final class MvcStreamScenarios {

    private MvcStreamScenarios() {
    }

    /** Counts the handler's writes; fails write number {@code failAt} (0: none). */
    static final class CountingHandler implements ResponseBodyEmitter.Handler {
        final IOException failure = new IOException("Broken pipe");
        final int failAt;
        int writes;

        CountingHandler() {
            this(0);
        }

        CountingHandler(int failAt) {
            this.failAt = failAt;
        }

        private void write() throws IOException {
            if (++writes == failAt) {
                throw failure;
            }
        }

        @Override
        public void send(Set<ResponseBodyEmitter.DataWithMediaType> items) throws IOException {
            write();
        }

        @Override
        public void send(Object data, MediaType mediaType) throws IOException {
            write();
        }
    }

    private static void initialize(ResponseBodyEmitter emitter, ResponseBodyEmitter.Handler h) throws Exception {
        Method m = ResponseBodyEmitter.class.getDeclaredMethod("initialize", ResponseBodyEmitter.Handler.class);
        m.setAccessible(true);
        m.invoke(emitter, h);
    }

    /** {@code early} SSE events before {@code initialize}, {@code late} after; @return {@code writes}, the emitter */
    public static Map<String, Object> sse(Boolean legacy, Integer early, Integer late) throws Exception {
        SseEmitter emitter = new SseEmitter();
        emitter.legacyCallGraph(legacy);
        CountingHandler h = new CountingHandler();
        int i = 0;
        for (; i < early; i++) {
            emitter.send(SseEmitter.event().id(Integer.toString(i)).data("event-" + i, null));
        }
        initialize(emitter, h);
        for (; i < early + late; i++) {
            emitter.send(SseEmitter.event().id(Integer.toString(i)).data("event-" + i, null));
        }
        Map<String, Object> ret = new HashMap<String, Object>();
        ret.put("writes", h.writes);
        ret.put("emitter", emitter);
        return ret;
    }

    /** One SSE event whose handler write {@code failAt} fails; @return {@code sameFailure}: send threw exactly that */
    public static Map<String, Object> sseFailure(Boolean legacy, Integer failAt) throws Exception {
        SseEmitter emitter = new SseEmitter();
        emitter.legacyCallGraph(legacy);
        CountingHandler h = new CountingHandler(failAt);
        initialize(emitter, h);
        Throwable thrown = null;
        try {
            emitter.send(SseEmitter.event().id("0").data("event-0", null));
        } catch (IOException e) {
            thrown = e;
        }
        Map<String, Object> ret = new HashMap<String, Object>();
        ret.put("sameFailure", thrown == h.failure);
        return ret;
    }

    /** A reactive value: the first element sent before {@code initialize}, the others after; @return {@code writes} */
    public static Map<String, Object> reactive(Boolean legacy, Boolean json, Object[] elements) throws Exception {
        ResponseBodyEmitter emitter = new ResponseBodyEmitter();
        emitter.legacyCallGraph(legacy);
        CountingHandler h = new CountingHandler();
        ReactiveTypeHandler.JsonEmitterSubscriber j = new ReactiveTypeHandler.JsonEmitterSubscriber(emitter);
        ReactiveTypeHandler.TextEmitterSubscriber t = new ReactiveTypeHandler.TextEmitterSubscriber(emitter);
        for (int i = 0; i < elements.length; i++) {
            if (i == 1) {
                initialize(emitter, h);
            }
            if (json) {
                j.send(elements[i]);
            } else {
                t.send(elements[i]);
            }
        }
        Map<String, Object> ret = new HashMap<String, Object>();
        ret.put("writes", h.writes);
        return ret;
    }

    /** {@code SseEmitter.send(Object)}: one event of plain data. */
    public static Map<String, Object> sseObject(Boolean legacy) throws Exception {
        SseEmitter emitter = new SseEmitter();
        emitter.legacyCallGraph(legacy);
        initialize(emitter, new CountingHandler());
        emitter.send("hello");
        Map<String, Object> ret = new HashMap<String, Object>();
        ret.put("emitter", emitter);
        return ret;
    }

    /** {@code send(List)} once before {@code initialize} and once after; @return {@code writes} */
    public static Map<String, Object> collection(Boolean legacy) throws Exception {
        ResponseBodyEmitter emitter = new ResponseBodyEmitter();
        emitter.legacyCallGraph(legacy);
        CountingHandler h = new CountingHandler();
        emitter.send(Arrays.asList("a", "b"));
        initialize(emitter, h);
        emitter.send(Arrays.asList("c", "d"));
        Map<String, Object> ret = new HashMap<String, Object>();
        ret.put("writes", h.writes);
        return ret;
    }
}
