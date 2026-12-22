package com.jitlogic.zorka.instrument.http;

import com.example.http.mvc.MvcRequest;
import com.example.http.mvc.MvcResponse;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.junit.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.Handler;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.jitlogic.zorka.instrument.http.SpringMvcStreamUnitTest.invoke;
import static org.junit.Assert.*;

/**
 * Application objects that fail every access of the {@code SPRING_MVC_STREAM_*} Probes (a part whose data cannot be
 * read, text whose every read fails) and a handler whose write fails: the stub emitter's {@code send} and
 * {@code initialize} deliver the same parts and throw the same exception, the request ends once, and nothing reaches
 * the processor guard.
 */
public class SpringMvcStreamFaultUnitTest extends SpringMvcTestBase {

    /** A part whose data cannot be read. */
    static class HostilePart extends DataWithMediaType {
        HostilePart() {
            super(null, null);
        }

        @Override
        public Object getData() {
            throw new InjectedFault("HostilePart.getData");
        }
    }

    /** Text whose every read fails. */
    static class HostileText implements CharSequence {
        @Override
        public int length() {
            throw new InjectedFault("HostileText.length");
        }

        @Override
        public char charAt(int index) {
            throw new InjectedFault("HostileText.charAt");
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            throw new InjectedFault("HostileText.subSequence");
        }

        @Override
        public String toString() {
            throw new InjectedFault("HostileText.toString");
        }
    }

    /** Records each send; the send of the given number fails with {@link #FAILURE}. */
    static final class FailingHandler implements Handler {
        static final IOException FAILURE = new IOException("Broken pipe");
        final List<Set<DataWithMediaType>> sent = new ArrayList<Set<DataWithMediaType>>();
        final int failAt;

        FailingHandler(int failAt) {
            this.failAt = failAt;
        }

        @Override
        public void send(Set<DataWithMediaType> items) throws IOException {
            sent.add(items);
            if (sent.size() == failAt) {
                throw FAILURE;
            }
        }

        @Override
        public void send(Object data, org.springframework.http.MediaType mediaType) throws IOException {
            send(java.util.Collections.singleton(new DataWithMediaType(data, mediaType)));
        }
    }

    @Test
    public void hostilePartsAndAFailingHandlerLeaveSendAndInitializeUnchanged() {
        final long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        final Object emitter = f.instantiate("org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter");
        final FailingHandler h = new FailingHandler(1);
        final Set<DataWithMediaType> parts = new LinkedHashSet<DataWithMediaType>();
        parts.add(new HostilePart());
        parts.add(new DataWithMediaType(new HostileText(), null));
        final Throwable[] thrown = new Throwable[3];

        Object servlet = f.instantiate("com.example.http.TestServlet", (Runnable) () -> {
            thrown[0] = invoke(emitter, "send", parts);
            thrown[1] = invoke(emitter, "initialize", h);
            thrown[2] = invoke(emitter, "send", parts);
        });
        f.clear();
        ((javax.servlet.Servlet) servlet).service(new MvcRequest("GET", "/stream"), new MvcResponse());

        assertNull(thrown[0]);
        assertSame("the replay's failure", FailingHandler.FAILURE, thrown[1]);
        assertNull(thrown[2]);
        assertEquals(2, h.sent.size());
        assertSame(parts, h.sent.get(1));
        List<TraceRecord> spans = f.spans();
        assertEquals(1, spans.size());
        Map<String, Object> a = f.attrs(spans.get(0));
        assertEquals(2L, a.get("http.response.stream.events"));
        assertEquals(0L, a.get("http.response.stream.size"));
        assertEquals("disconnect", a.get("http.response.stream.close"));
        HttpModule http = f.fixture().module(HttpModule.class);
        assertEquals(0L, http.activeRequests());
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    /** {@code send(Object, MediaType)} with text whose reads fail and a handler failing the write. */
    @Test
    public void hostileObjectAndAFailingWriteLeaveSendOfAnObjectUnchanged() {
        final long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        final Object emitter = f.instantiate("org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter");
        final FailingHandler h = new FailingHandler(2);
        final HostileText text = new HostileText();
        final Throwable[] thrown = new Throwable[3];

        Object servlet = f.instantiate("com.example.http.TestServlet", (Runnable) () -> {
            thrown[0] = invoke(emitter, "send", (Object) text);
            thrown[1] = invoke(emitter, "initialize", h);
            thrown[2] = invoke(emitter, "send", (Object) text);
        });
        f.clear();
        ((javax.servlet.Servlet) servlet).service(new MvcRequest("GET", "/stream"), new MvcResponse());

        assertNull(thrown[0]);
        assertNull(thrown[1]);
        assertSame(FailingHandler.FAILURE, thrown[2]);
        assertEquals(2, h.sent.size());
        assertSame(text, h.sent.get(1).iterator().next().getData());
        Map<String, Object> a = f.attrs(f.spans().get(0));
        assertEquals(2L, a.get("http.response.stream.events"));
        assertEquals(0L, a.get("http.response.stream.size"));
        assertEquals("disconnect", a.get("http.response.stream.close"));
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
