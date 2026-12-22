package com.example.codecs;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.AbstractJacksonEncoder;
import org.springframework.http.codec.json.Jackson2JsonDecoder;
import org.springframework.http.codec.json.Jackson2JsonEncoder;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Messages, headers, buffers and hints whose methods the Probes call throw, for the codec Probes; what the Spring
 * fakes themselves call works.
 */
public final class HostileScenarios {

    private HostileScenarios() {
    }

    /** Headers whose content type and length cannot be read. */
    static final class HostileHeaders extends HttpHeaders {
        @Override
        public MediaType getContentType() {
            throw new InjectedFault("HttpHeaders.getContentType");
        }

        @Override
        public long getContentLength() {
            throw new InjectedFault("HttpHeaders.getContentLength");
        }
    }

    static final class HostileRequest extends ServerHttpRequestDecorator {
        HostileRequest(ServerHttpRequest delegate) {
            super(delegate);
        }

        @Override
        public ServerHttpRequest getDelegate() {
            throw new InjectedFault("ServerHttpRequestDecorator.getDelegate");
        }
    }

    static final class HostileResponse extends ServerHttpResponseDecorator {
        HostileResponse(ServerHttpResponse delegate) {
            super(delegate);
        }

        @Override
        public ServerHttpResponse getDelegate() {
            throw new InjectedFault("ServerHttpResponseDecorator.getDelegate");
        }
    }

    static final class HostileHeadersResponse extends ServerHttpResponseDecorator {
        private final HttpHeaders headers = new HostileHeaders();

        HostileHeadersResponse(ServerHttpResponse delegate) {
            super(delegate);
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }
    }

    static final class HostileBuffer extends DefaultDataBuffer {
        HostileBuffer(String s) {
            super(s.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public int readableByteCount() {
            throw new InjectedFault("DataBuffer.readableByteCount");
        }
    }

    static final class HostileHints extends HashMap<String, Object> {
        @Override
        public boolean isEmpty() {
            throw new InjectedFault("Map.isEmpty");
        }
    }

    /**
     * Hints that fail only in one processor of {@code SpringCodecModule} (the application's own calls work).
     */
    static final class ProcessorHostileHints extends HashMap<String, Object> {
        private final String processor;
        private int faults;

        ProcessorHostileHints(String processor) {
            this.processor = processor;
            put("hint", "value");
        }

        @Override
        public boolean isEmpty() {
            for (StackTraceElement e : new Throwable().getStackTrace()) {
                if (e.getClassName().endsWith(".SpringCodecModule") && e.getMethodName().contains(processor)) {
                    faults++;
                    throw new InjectedFault("Map.isEmpty");
                }
            }
            return super.isEmpty();
        }
    }

    /** @return hints that throw when the processor made by the method {@code processor} looks at them */
    public static Map<String, Object> hintsFailingIn(String processor) {
        return new ProcessorHostileHints(processor);
    }

    /** @return how often {@link #hintsFailingIn} hints threw */
    public static int faults(Map<String, Object> hints) {
        return ((ProcessorHostileHints) hints).faults;
    }

    /** Reads through the MVC call site a message whose headers throw; @return the result, or the exception */
    public static Object mvcRead(RuntimeException failure, boolean noHeaders) {
        final ServletServerHttpRequest msg = new ServletServerHttpRequest() {
            @Override
            public HttpHeaders getHeaders() {
                if (noHeaders) {
                    throw new InjectedFault("HttpInputMessage.getHeaders");
                }
                return new HostileHeaders();
            }
        };
        final Object[] ret = new Object[1];
        MvcScenarios.run(true, () -> {
            try {
                ret[0] = new MvcScenarios.BodyProcessor(failure, null, -1).read(msg);
            } catch (Exception e) {
                ret[0] = e;
            }
        });
        return ret[0];
    }

    /** Writes through the MVC call site a response whose headers throw; @return what the call site threw, or null */
    public static Object mvcWrite() {
        final Object[] ret = new Object[1];
        MvcScenarios.run(true, () -> {
            try {
                new MvcScenarios.BodyProcessor(null, null, -1).respond(new ServletServerHttpResponse() {
                    @Override
                    public HttpHeaders getHeaders() {
                        throw new InjectedFault("ServletServerHttpResponse.getHeaders");
                    }
                });
            } catch (Exception e) {
                ret[0] = e;
            }
        });
        return ret[0];
    }

    /** Wraps the flow's messages: {@code delegate} ones that cannot be unwrapped, else a response without readable headers. */
    public static void messages(Map<String, Object> flow, boolean delegate) {
        ServerHttpResponse res = (ServerHttpResponse) flow.get("response");
        if (delegate) {
            flow.put("request", new HostileRequest((ServerHttpRequest) flow.get("request")));
            flow.put("response", new HostileResponse(res));
        } else {
            flow.put("response", new HostileHeadersResponse(res));
        }
    }

    public static Map<String, Object> hints() {
        return new HostileHints();
    }

    /** Decodes a buffer whose size cannot be read; @return the value, or the exception */
    public static Object decode(String body, Map<String, Object> hints) {
        try {
            return new Jackson2JsonDecoder().decode(new HostileBuffer(body), ResolvableType.forClass(Object.class),
                null, hints);
        } catch (RuntimeException e) {
            return e;
        }
    }

    /**
     * {@code encodeValue} of the {@code kind} encoder with a factory that gives one buffer, whose size cannot be
     * read when {@code hostile}.
     *
     * @return the factory's buffer and what {@code encodeValue} returned (or threw)
     */
    public static Object[] encode(String kind, Object value, final boolean hostile, Map<String, Object> hints) {
        final Object[] ret = new Object[2];
        DataBufferFactory factory = new DataBufferFactory() {
            @Override
            public DataBuffer wrap(byte[] bytes) {
                DataBuffer b = hostile ? new HostileBuffer("x") : new DefaultDataBuffer(bytes);
                ret[0] = b;
                return b;
            }
        };
        ResolvableType type = ResolvableType.forClass(Object.class);
        try {
            if ("j3".equals(kind)) {
                AbstractJacksonEncoder e = new JacksonJsonEncoder(new HashMap<String, Object>());
                ret[1] = e.encodeValue(value, factory, type, null, hints);
            } else {
                ret[1] = new Jackson2JsonEncoder(new HashMap<String, Object>()).encodeValue(value, factory, type, null,
                    hints);
            }
        } catch (RuntimeException e) {
            ret[1] = e;
        }
        return ret;
    }
}
