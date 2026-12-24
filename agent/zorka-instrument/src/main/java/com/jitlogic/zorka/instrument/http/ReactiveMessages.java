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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.instrument.TypeCheck;

import java.util.Locale;

/**
 * What the Probes read of Spring's HTTP messages, per request and per body value: the native request or response
 * under a reactive message, headers, media type and buffer sizes. The kind of a message class is found once per class,
 * by names: Spring's own classes are read through views, any other class (an application's) by name as its properties
 * are found, silently when it has none. A getter that throws gives null.
 */
public final class ReactiveMessages {

    private static final String SPRING_HTTP = "org.springframework.http.";
    private static final TypeCheck[] DECORATORS = {
        TypeCheck.of("org.springframework.http.server.reactive.ServerHttpRequestDecorator"),
        TypeCheck.of("org.springframework.http.server.reactive.ServerHttpResponseDecorator"),
        TypeCheck.of("org.springframework.http.client.reactive.ClientHttpRequestDecorator"),
        TypeCheck.of("org.springframework.http.client.reactive.ClientHttpResponseDecorator")};
    private static final TypeCheck RESPONSE_DECORATOR = DECORATORS[1];

    private enum Kind { DECORATOR, REQUEST, RESPONSE, OTHER }

    private static final ClassValue<Kind> KINDS = new ClassValue<Kind>() {
        @Override
        protected Kind computeValue(Class<?> type) {
            for (TypeCheck t : DECORATORS) {
                if (t.matches(type)) {
                    return Kind.DECORATOR;
                }
            }
            if (!type.getName().startsWith(SPRING_HTTP)) {
                return Kind.OTHER;
            }
            return TypeCheck.isA(type, "org.springframework.http.server.reactive.AbstractServerHttpRequest")
                || TypeCheck.isA(type, "org.springframework.http.client.reactive.ClientHttpRequest") ? Kind.REQUEST
                : TypeCheck.isA(type, "org.springframework.http.server.reactive.AbstractServerHttpResponse")
                ? Kind.RESPONSE : Kind.OTHER;
        }
    };

    private final Dyn dyn;
    private final DynView<DecoratorView> decoratorView;
    private final DynView<NativeRequestView> requestView;
    private final DynView<NativeResponseView> responseView;
    private final DynView<HttpMessageView> messageView;
    private final DynView<HttpHeadersView> headersView;
    private final DynView<MediaTypeView> mediaTypeView;
    private final DynView<DataBufferView> bufferView;

    public ReactiveMessages(Dyn dyn) {
        this.dyn = dyn;
        this.decoratorView = dyn.view(DecoratorView.class);
        this.requestView = dyn.view(NativeRequestView.class);
        this.responseView = dyn.view(NativeResponseView.class);
        this.messageView = dyn.view(HttpMessageView.class);
        this.headersView = dyn.view(HttpHeadersView.class);
        this.mediaTypeView = dyn.view(MediaTypeView.class);
        this.bufferView = dyn.view(DataBufferView.class);
    }

    /** @return the message under at most {@code max} decorators ({@code getDelegate()}, or any {@code delegate}) */
    Object undecorated(Object message, int max) {
        Object m = message;
        for (int i = 0; i < max && m != null; i++) {
            Kind k = KINDS.get(m.getClass());
            if (k == Kind.REQUEST || k == Kind.RESPONSE) {
                break;
            }
            Object d = k == Kind.DECORATOR ? decoratorView.of(m).getDelegate() : dyn.get(m, "delegate");
            if (d == null || d == m) {
                break;
            }
            m = d;
        }
        return m;
    }

    /** @return the server response under Spring's response decorators only, at most {@code max} */
    public Object undecoratedResponse(Object message, int max) {
        Object m = message;
        for (int i = 0; i < max && RESPONSE_DECORATOR.is(m); i++) {
            Object d = decoratorView.of(m).getDelegate();
            if (d == null) {
                break;
            }
            m = d;
        }
        return m;
    }

    /** @return {@code getNativeRequest()} of a message (not unwrapped), or null */
    public Object nativeRequest(Object message) {
        if (message == null) {
            return null;
        }
        switch (KINDS.get(message.getClass())) {
            case REQUEST:
                return requestView.of(message).getNativeRequest();
            case RESPONSE:
                return null;
            default:
                return dyn.get(message, "nativeRequest");
        }
    }

    /** @return {@code getNativeResponse()} of a message (not unwrapped), or null */
    public Object nativeResponse(Object message) {
        if (message == null) {
            return null;
        }
        switch (KINDS.get(message.getClass())) {
            case RESPONSE:
                return responseView.of(message).getNativeResponse();
            case REQUEST:
                return null;
            default:
                return dyn.get(message, "nativeResponse");
        }
    }

    /** @return the {@code HttpHeaders} of an {@code HttpMessage}, or null */
    HttpHeadersView headers(Object message) {
        HttpMessageView m = messageView.of(message);
        return m != null ? headersView.of(m.getHeaders()) : null;
    }

    /** @return {@code type/subtype} of the {@code Content-Type} of an {@code HttpMessage}, lower-cased; or null */
    public String mediaType(Object message) {
        return mediaType(headers(message));
    }

    /** @return {@code type/subtype} of the {@code Content-Type}, lower-cased; or null */
    String mediaType(HttpHeadersView headers) {
        MediaTypeView ct = headers != null ? mediaTypeView.of(headers.getContentType()) : null;
        Object type = ct != null ? ct.getType() : null;
        Object sub = type != null ? ct.getSubtype() : null;
        if ("json".equals(sub) && "application".equals(type)) {
            return "application/json";
        }
        return sub != null ? (type + "/" + sub).toLowerCase(Locale.ROOT) : null;
    }

    /** @return {@code readableByteCount()} of a {@code DataBuffer}, or null */
    public Object size(Object buffer) {
        return buffer != null ? bufferView.of(buffer).readableByteCount() : null;
    }
}
