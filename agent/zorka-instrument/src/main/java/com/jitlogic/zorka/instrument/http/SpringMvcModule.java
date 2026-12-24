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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

import java.io.IOException;
import java.util.Collection;

/**
 * Spring MVC data on the servlet {@code http} server Span (Module {@code http/spring-mvc}): the matched route and the
 * handler method, the exception a {@code HandlerExceptionResolver} resolved, and the view render. Three Probes on
 * {@code DispatcherServlet}, in Probe Group {@code http.server}, matched by class and method name only, so one
 * registration serves the {@code javax} and the {@code jakarta} Framework generations.
 *
 * <p>The Module has no request state, Span, metric or terminal event of its own: its Probes only call the thread
 * forms of {@link HttpModule}'s server-span setters, which reach the request bound by the server begin point; the
 * terminal event writes {@code http.route} and {@code error.type} and records the route label of the server
 * metric. Every processor catches {@code RuntimeException}: a value it cannot read is missing, never a failure of
 * the application's call.</p>
 *
 * <p>Streams ({@code ResponseBodyEmitter}, {@code SseEmitter}, a reactive return value streamed through an emitter):
 * {@code SPRING_MVC_STREAM_INIT} attaches {@link HttpModule}'s stream state to the request at
 * {@code ResponseBodyEmitter.initialize} on the request thread, keyed by the emitter; {@code SPRING_MVC_STREAM_SEND}
 * counts each {@code sendInternal(Set)} call (any thread) as one event with the sizes of its {@code CharSequence}
 * (UTF-8) and {@code byte[]} parts, and an {@code IOException} out of it as a failed send;
 * {@code SPRING_MVC_STREAM_SEND_OBJECT} does the same for {@code ResponseBodyEmitter.send(Object, MediaType)}, which
 * bypasses {@code sendInternal(Set)}. Two callers send one event through several {@code send(Object, MediaType)}
 * calls; a Probe on each groups the calls of the thread, so the first part is the event and the later ones add bytes
 * only: {@code SPRING_MVC_STREAM_JSON} on the subscriber that streams JSON lines (the element, then a newline), and
 * {@code SPRING_MVC_STREAM_SSE} on {@code SseEmitter.send(SseEventBuilder)}, which has such calls on Spring 6.0.0 to
 * 6.0.8 only (no {@code sendInternal(Set)} there). The first failed send ends the async request through
 * {@link HttpModule#streamFailed} (outcome {@code abort}, close {@code disconnect}); the container's later end loses
 * the guard's race. Sends made before {@code initialize} (no {@code handler} yet) are counted when made, in a state
 * the emitter's {@code initialize} attaches; their replay inside {@code initialize} ({@code sendInternal} of its
 * own {@code earlySendAttempts}, or per part through {@code sendInternal(Object, MediaType)} on 6.0.0 to 6.0.8) is not
 * counted again. The emitter is never wrapped.</p>
 */
public class SpringMvcModule extends AgentModule {

    static final String DISPATCHER = "org.springframework.web.servlet.DispatcherServlet";
    static final String BEST_MATCHING_PATTERN = "org.springframework.web.servlet.HandlerMapping.bestMatchingPattern";

    private static final String REQ = "REQ";
    private static final String RESP = "RESP";
    private static final String EX = "EX";
    private static final String CHAIN = "CHAIN";
    private static final String MV = "MV";
    private static final String STREAM = "STREAM";
    private static final String THIS = "THIS";
    private static final String ITEMS = "ITEMS";
    static final String EMITTER = "org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter";
    static final String SSE_EMITTER = "org.springframework.web.servlet.mvc.method.annotation.SseEmitter";

    static final String JSON_SUBSCRIBER =
        "org.springframework.web.servlet.mvc.method.annotation.ReactiveTypeHandler$JsonEmitterSubscriber";

    /** An event sent part by part through {@code send(Object, MediaType)} on this thread. */
    private static final class SendGroup {
        int depth;
        /** The stream whose event was counted at the group's first part; null before it. */
        HttpStream stream;
    }

    private final HttpModule http;
    private final Dyn dyn;
    private final DynView<DispatchRequestView> requestView;
    private final DynView<HandlerChainView> chainView;
    private final HandlerNames handlerNames;
    private final ThreadLocal<SendGroup> sendGroup = new ThreadLocal<SendGroup>();

    public SpringMvcModule(ModuleContext ctx) {
        super(ctx);
        http = ctx.require(HttpModule.class);
        dyn = ctx.dyn();
        requestView = dyn.view(DispatchRequestView.class);
        chainView = dyn.view(HandlerChainView.class);
        handlerNames = new HandlerNames(dyn);
        handler();
        exception();
        render();
        streams();
    }

    /** {@code ResponseBodyEmitter.initialize} and {@code sendInternal}: the stream state and its events. */
    private void streams() {
        Spy spy = ctx.spy();
        http.serverGroup().add(
            spy.instrument("SPRING_MVC_STREAM_INIT")
                .onEnter(spy.fetchArg(THIS, 0), streamInit())
                .onReturn(streamInitDone())
                .onError(streamInitDone())
                .include(spy.byMethod(0, EMITTER, "initialize", null)),
            spy.instrument("SPRING_MVC_STREAM_SEND")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ITEMS, 1), streamSend())
                .onError(spy.fetchError(EX), streamSendFailed())
                .include(spy.byMethod(0, EMITTER, "sendInternal", null, "java.util.Set")),
            // send(Object, MediaType) writes through the handler or buffers itself, never through sendInternal;
            // matched on ResponseBodyEmitter only: SseEmitter's override sends through send(Set).
            spy.instrument("SPRING_MVC_STREAM_SEND_OBJECT")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ITEMS, 1), streamSendObject())
                .onError(spy.fetchError(EX), streamSendFailed())
                .include(spy.byMethod(0, EMITTER, "send", null, "java.lang.Object",
                    "org.springframework.http.MediaType")),
            // an element of a JSON-lines value and its newline are one event
            spy.instrument("SPRING_MVC_STREAM_JSON")
                .onEnter(groupEnter())
                .onReturn(groupExit())
                .onError(groupExit())
                .include(spy.byMethod(0, JSON_SUBSCRIBER, "send", null, "java.lang.Object")),
            // 6.0.0 to 6.0.8: the parts of an SSE event, each sent through send(Object, MediaType), are one event
            spy.instrument("SPRING_MVC_STREAM_SSE")
                .onEnter(groupEnter())
                .onReturn(groupExit())
                .onError(groupExit())
                .include(spy.byMethod(0, SSE_EMITTER, "send", null,
                    SSE_EMITTER + "$SseEventBuilder")));
    }

    /** {@code DispatcherServlet.getHandler}: the route and the handler method of the REQUEST dispatch. */
    private void handler() {
        Spy spy = ctx.spy();
        // Not a begin point: it runs inside the server Span, so it carries no guard.
        http.serverGroup().add(spy.instrument("SPRING_MVC_HANDLER")
            .onEnter(spy.fetchArg(REQ, 1))
            .onReturn(spy.fetchRetVal(CHAIN), handlerAttrs())
            .include(spy.byMethod(Spy.AC_PROTECTED, DISPATCHER, "getHandler", null)));
    }

    /** {@code DispatcherServlet.processHandlerException}: a 5xx the resolver resolved, or an exception it rethrew. */
    private void exception() {
        Spy spy = ctx.spy();
        http.serverGroup().add(spy.instrument("SPRING_MVC_EXCEPTION")
            .onEnter(spy.fetchArg(REQ, 1), spy.fetchArg(RESP, 2), spy.fetchArg(EX, 4))
            .onReturn(resolvedError())
            .onError(spy.fetchError("THROWN"), thrownError())
            .include(spy.byMethod(Spy.AC_PROTECTED, DISPATCHER, "processHandlerException", null)));
    }

    /** {@code DispatcherServlet.render}: the view name and the render duration. */
    private void render() {
        Spy spy = ctx.spy();
        http.serverGroup().add(spy.instrument("SPRING_MVC_RENDER")
            .onEnter(spy.fetchArg(MV, 1))
            .onSubmit(viewAttrs())
            .include(spy.byMethod(Spy.AC_PROTECTED, DISPATCHER, "render", null)));
    }

    private SpyProcessor handlerAttrs() {
        return rec -> {
            try {
                Object chain = rec.get(CHAIN);
                DispatchRequestView view = requestView.of(rec.get(REQ));
                if (chain == null || view == null || !"REQUEST".equals(dispatcherType(view))) {
                    return rec;
                }
                Object pattern = view.getAttribute(BEST_MATCHING_PATTERN);
                if (pattern != null) {
                    http.setServerRoute(pattern.toString());
                }
                String function = handlerNames.functionName(chainView.of(chain).getHandler());
                if (function != null) {
                    http.setServerAttr("code.function.name", function);
                }
            } catch (RuntimeException e) {
                // A value that cannot be read is missing.
            }
            return rec;
        };
    }

    private SpyProcessor resolvedError() {
        return rec -> {
            try {
                if (requestOrAsync(rec.get(REQ))) {
                    Object status = dyn.call(rec.get(RESP), "getStatus");
                    if (status instanceof Number && ((Number) status).intValue() >= 500) {
                        http.setServerError(rec.get(EX));
                    }
                }
            } catch (RuntimeException e) {
                // A value that cannot be read is missing.
            }
            return rec;
        };
    }

    private SpyProcessor thrownError() {
        return rec -> {
            try {
                if (requestOrAsync(rec.get(REQ))) {
                    http.setServerError(rec.get("THROWN"));
                }
            } catch (RuntimeException e) {
                // A value that cannot be read is missing.
            }
            return rec;
        };
    }

    private SpyProcessor viewAttrs() {
        return rec -> {
            try {
                String name = viewName(rec.get(MV));
                if (name != null) {
                    http.setServerAttr("spring.mvc.view.name", name);
                    Object t = rec.get("T");
                    if (t instanceof Number) {
                        http.setServerAttr("spring.mvc.view.render_duration", ((Number) t).longValue() / 1e9);
                    }
                }
            } catch (RuntimeException e) {
                // A value that cannot be read is missing.
            }
            return rec;
        };
    }

    private SpyProcessor streamInit() {
        return rec -> {
            try {
                HttpStream s = http.serverStream(rec.get(THIS));
                if (s != null) {
                    s.initializing(true);
                    rec.put(STREAM, s);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    private SpyProcessor streamInitDone() {
        return rec -> {
            try {
                Object s = rec.get(STREAM);
                if (s instanceof HttpStream) {
                    ((HttpStream) s).initializing(false);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * One event of the emitter in {@code THIS}: the state attached to it, else (no {@code handler} yet: an early
     * send) the one made for its early sends; the replay of {@code initialize} (its own {@code earlySendAttempts},
     * read only while {@code initialize} runs) is skipped, another thread's send meanwhile (6.2+) is not.
     */
    private SpyProcessor streamSend() {
        return rec -> {
            try {
                Object emitter = rec.get(THIS);
                HttpStream s = emitterStream(emitter);
                if (s == null) {
                    return rec;
                }
                rec.put(STREAM, s);
                Object items = rec.get(ITEMS);
                if (!(items instanceof Collection) || ((Collection<?>) items).isEmpty()
                    || (s.initializing() && items == dyn.field(emitter, "earlySendAttempts"))) {
                    return rec;
                }
                long size = 0;
                for (Object item : (Collection<?>) items) {
                    size += partSize(dyn.call(item, "getData"));
                }
                s.event(size);
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * {@code send(Object, MediaType)}: one event of the object in {@code ITEMS}, early (no handler yet) or not; in a
     * group ({@link SendGroup}) only the first part is one, counted before its write can fail, later parts add bytes.
     */
    private SpyProcessor streamSendObject() {
        return rec -> {
            try {
                HttpStream s = emitterStream(rec.get(THIS));
                if (s != null) {
                    rec.put(STREAM, s);
                    long size = partSize(rec.get(ITEMS));
                    SendGroup group = sendGroup.get();
                    if (group != null && group.stream == s) {
                        s.bytes(size);
                    } else {
                        s.event(size);
                        if (group != null) {
                            group.stream = s;
                        }
                    }
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    private SpyProcessor groupEnter() {
        return rec -> {
            try {
                SendGroup group = sendGroup.get();
                if (group == null) {
                    group = new SendGroup();
                    sendGroup.set(group);
                }
                group.depth++;
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    private SpyProcessor groupExit() {
        return rec -> {
            try {
                SendGroup group = sendGroup.get();
                if (group != null && --group.depth <= 0) {
                    sendGroup.remove();
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** @return the state attached to the emitter, else (no {@code handler} yet: an early send) the early one */
    private HttpStream emitterStream(Object emitter) {
        HttpStream s = http.stream(emitter);
        if (s == null && emitter != null && dyn.field(emitter, "handler") == null) {
            s = http.earlyStream(emitter);
        }
        return s;
    }

    /** @return size of a part known without serializing; 0 for an object or a part that cannot be read */
    private static long partSize(Object data) {
        try {
            return data instanceof CharSequence ? HttpModule.utf8Length((CharSequence) data)
                : data instanceof byte[] ? ((byte[]) data).length : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private SpyProcessor streamSendFailed() {
        return rec -> {
            try {
                Object s = rec.get(STREAM);
                Object ex = rec.get(EX);
                if (s instanceof HttpStream && ex instanceof IOException) {
                    ((HttpStream) s).sendFailed();
                    // the client went away: the request ends now, not when the container notices (Boot 3.0 never)
                    http.streamFailed((HttpStream) s, ex);
                }
            } catch (RuntimeException e) {
                // never into the application
            }
            return rec;
        };
    }

    /** @return the view name, {@code redirect} or {@code forward} for those prefixes, else the View class name */
    private String viewName(Object mv) {
        Object name = dyn.get(mv, "viewName");
        if (name != null) {
            String s = name.toString();
            return s.startsWith("redirect:") ? "redirect" : s.startsWith("forward:") ? "forward" : s;
        }
        Object view = dyn.get(mv, "view");
        if (view != null) {
            String simple = view.getClass().getSimpleName();
            return simple.isEmpty() ? null : simple;
        }
        return null;
    }

    /** @return true for a {@code REQUEST} or an {@code ASYNC} dispatch (an unknown type is neither) */
    private boolean requestOrAsync(Object req) {
        DispatchRequestView view = requestView.of(req);
        String type = view != null ? dispatcherType(view) : null;
        return "REQUEST".equals(type) || "ASYNC".equals(type);
    }

    private static String dispatcherType(DispatchRequestView req) {
        return String.valueOf(req.getDispatcherType());
    }
}
