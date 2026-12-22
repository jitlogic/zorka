package com.example.codecs;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.example.http.TestServlet;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.servlet.mvc.method.annotation.AbstractMessageConverterMethodProcessor;

/**
 * Spring MVC bodies: the read and write call sites of a {@code @RequestBody}/{@code @ResponseBody} processor, inside
 * a servlet request ({@code inServer}) or on a plain thread.
 */
public final class MvcScenarios {

    private MvcScenarios() {
    }

    /** A converter that reads (or fails with {@code failure}) and writes {@code contentType}, with a length or not. */
    public static final class BodyProcessor extends AbstractMessageConverterMethodProcessor {

        private final RuntimeException failure;
        private final String contentType;
        private final long length;

        BodyProcessor(RuntimeException failure, String contentType, long length) {
            this.failure = failure;
            this.contentType = contentType;
            this.length = length;
        }

        @Override
        protected Object convert(HttpInputMessage inputMessage) {
            if (failure != null) {
                throw failure;
            }
            return "value";
        }

        @Override
        protected void write(Object value, ServletServerHttpResponse outputMessage) {
            if (contentType != null) {
                outputMessage.getHeaders().setContentType(MediaType.parseMediaType(contentType));
            }
            if (length >= 0) {
                outputMessage.getHeaders().setContentLength(length);
            }
        }

        Object read(HttpInputMessage msg) throws Exception {
            return readWithMessageConverters(msg, null, String.class);
        }

        void respond(ServletServerHttpResponse res) throws Exception {
            writeWithMessageConverters("value", null, new ServletServerHttpRequest(), res);
        }
    }

    /**
     * Reads a request body of {@code contentType} and {@code length} (-1: none) through the read call site.
     *
     * @return what the call site threw, or null
     */
    public static Throwable read(boolean inServer, String contentType, long length, RuntimeException failure) {
        return read(new ServletServerHttpRequest(), inServer, contentType, length, failure);
    }

    /** Reads a part of a multipart request ({@code @RequestPart}) in a server request, through the same call site. */
    public static Throwable readPart(String contentType, long length) {
        return read(new org.springframework.web.multipart.support.RequestPartServletServerHttpRequest(), true,
            contentType, length, null);
    }

    private static Throwable read(final ServletServerHttpRequest msg, boolean inServer, String contentType,
                                  long length, RuntimeException failure) {
        if (contentType != null) {
            msg.getHeaders().set("Content-Type", contentType);
        }
        if (length >= 0) {
            msg.getHeaders().setContentLength(length);
        }
        final BodyProcessor p = new BodyProcessor(failure, null, -1);
        final Throwable[] thrown = new Throwable[1];
        run(inServer, () -> {
            try {
                p.read(msg);
            } catch (Exception e) {
                thrown[0] = e;
            }
        });
        return thrown[0];
    }

    /** Writes a response body: the converter sets {@code contentType} and {@code length} (-1: none). */
    public static void write(boolean inServer, String contentType, long length) {
        final BodyProcessor p = new BodyProcessor(null, contentType, length);
        run(inServer, () -> {
            try {
                p.respond(new ServletServerHttpResponse());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    static void run(boolean inServer, Runnable body) {
        if (inServer) {
            new TestServlet(body).service(new TestRequest("POST", "/codecs/json"), new TestResponse(200));
        } else {
            body.run();
        }
    }
}
