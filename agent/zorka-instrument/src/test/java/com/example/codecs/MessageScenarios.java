package com.example.codecs;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.BrokenServerHttpResponse;
import org.springframework.http.server.reactive.ReactorServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import reactor.core.publisher.Flux;

import java.util.Map;

/** Message classes of an application, put into the flow of {@link ReactiveScenarios#server}. */
public final class MessageScenarios {

    private MessageScenarios() {
    }

    /** A request that is no Spring decorator and shows what it wraps only in a private field. */
    static final class FieldRequest implements ServerHttpRequest {
        private final ServerHttpRequest delegate;

        FieldRequest(ServerHttpRequest delegate) {
            this.delegate = delegate;
        }

        @Override
        public String getPath() {
            return delegate.getPath();
        }

        @Override
        public HttpHeaders getHeaders() {
            return delegate.getHeaders();
        }

        @Override
        public Flux<DataBuffer> getBody() {
            return delegate.getBody();
        }
    }

    /** As {@link FieldRequest}, for a response. */
    static final class FieldResponse implements ServerHttpResponse {
        private final ServerHttpResponse delegate;

        FieldResponse(ServerHttpResponse delegate) {
            this.delegate = delegate;
        }

        @Override
        public HttpHeaders getHeaders() {
            return delegate.getHeaders();
        }
    }

    /** A response that leads to no other message and to no native response. */
    static final class OpaqueResponse implements ServerHttpResponse {
        private final HttpHeaders headers = new HttpHeaders();

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }
    }

    /** An application's subclass of a server's response, whose native response cannot be read. */
    static final class AppBrokenResponse extends ReactorServerHttpResponse {
        AppBrokenResponse() {
            super(null);
        }

        @Override
        public <T> T getNativeResponse() {
            throw new IllegalStateException("getNativeResponse");
        }
    }

    /** Replaces the messages of the flow: {@code field}, {@code opaque}, {@code broken} or {@code appBroken}. */
    public static void messages(Map<String, Object> flow, String kind) {
        switch (kind) {
            case "field":
                flow.put("request", new FieldRequest((ServerHttpRequest) flow.get("request")));
                flow.put("response", new FieldResponse((ServerHttpResponse) flow.get("response")));
                break;
            case "opaque":
                flow.put("response", new OpaqueResponse());
                break;
            case "broken":
                flow.put("response", new BrokenServerHttpResponse());
                break;
            default:
                flow.put("response", new AppBrokenResponse());
        }
    }
}
