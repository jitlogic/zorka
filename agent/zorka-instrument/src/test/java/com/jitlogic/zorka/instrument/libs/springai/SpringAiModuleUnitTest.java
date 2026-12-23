package com.jitlogic.zorka.instrument.libs.springai;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.example.http.Wire;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import okhttp3.Call;
import okhttp3.Interceptor;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.ai.Guarded;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingResponseMetadata;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequest;

import java.io.IOException;
import java.net.URI;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.Assert.*;

/**
 * Module {@code libs/springai} through the real dispatch, on instrumented fixture classes named as Spring AI's over a
 * fixture wire client: one client Span per outermost model call, its {@code gen_ai.*} attributes, the two metrics, and
 * no read of any content (every content getter of the fixtures throws and is counted, {@link Guarded}).
 */
public class SpringAiModuleUnitTest {

    private static final String CHAT = "org.springframework.ai.openai.OpenAiChatModel";
    private static final String EMBEDDING = "org.springframework.ai.openai.OpenAiEmbeddingModel";

    private HttpDispatchFixture f;

    @Before
    public void setUp() {
        Guarded.TOUCHED.set(0);
    }

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
        assertEquals("no content was read", 0, Guarded.TOUCHED.get());
    }

    private void start(String... props) {
        f = HttpDispatchFixture.start(new String[]{"http", "libs/springai"}, props);
    }

    private Wire wire(int... statuses) {
        return (Wire) f.instantiate("com.example.http.WireClient", (Object) statuses);
    }

    private ChatModel chat(Wire wire, String defaultModel, Supplier<ChatResponse> reply) {
        return (ChatModel) f.instantiate(CHAT, wire, new ChatOptions(defaultModel), reply);
    }

    private EmbeddingModel embedding(String model, Supplier<EmbeddingResponse> reply) {
        return (EmbeddingModel) f.instantiate(EMBEDDING, wire(200), new EmbeddingOptions(model), reply);
    }

    private static Supplier<ChatResponse> reply(Integer input, Integer output) {
        ChatResponse r = ChatResponse.of("gpt-x-0613", new Usage(input, output), "STOP");
        return () -> r;
    }

    private static Prompt prompt(String model) {
        return new Prompt("SECRET", model != null ? new ChatOptions(model) : null);
    }

    /** Runs the body in a server request and gives the attributes of the one client Span. */
    private Map<String, Object> clientSpan(Runnable body) {
        List<TraceRecord> spans = clientSpans(body);
        assertEquals(f.spans().toString(), 1, spans.size());
        assertEquals("http", f.type(spans.get(0)));
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
        return f.attrs(spans.get(0));
    }

    private List<TraceRecord> clientSpans(Runnable body) {
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate("com.example.http.TestServlet", body);
        f.clear();
        servlet.service(new TestRequest("GET", "/front"), new TestResponse(200));
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord s : f.spans()) {
            if ("CLIENT".equals(f.attrs(s).get("span.kind"))) {
                ret.add(s);
            }
        }
        return ret;
    }

    private static void assertNoTokens(Map<String, Object> attrs) {
        assertFalse(attrs.toString(), attrs.containsKey("gen_ai.usage.input_tokens"));
        assertFalse(attrs.toString(), attrs.containsKey("gen_ai.usage.output_tokens"));
    }

    // chat

    @Test
    public void aChatCallIsOneClientSpanWithItsAttributesAndMetrics() {
        start();
        ChatModel model = chat(wire(200), "gpt-default", reply(12, 7));
        ChatResponse[] result = new ChatResponse[1];

        Map<String, Object> attrs = clientSpan(() -> result[0] = model.call(prompt("gpt-x")));

        assertNotNull(result[0]);
        assertEquals("chat", attrs.get("gen_ai.operation.name"));
        assertEquals("openai", attrs.get("gen_ai.provider.name"));
        assertEquals("gpt-x", attrs.get("gen_ai.request.model"));
        assertEquals("gpt-x-0613", attrs.get("gen_ai.response.model"));
        assertEquals("12", String.valueOf(attrs.get("gen_ai.usage.input_tokens")));
        assertEquals("7", String.valueOf(attrs.get("gen_ai.usage.output_tokens")));
        assertEquals("stop", attrs.get("gen_ai.response.finish_reasons"));
        assertEquals("http://svc:81/v1/chat/completions", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals(81, attrs.get("server.port"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertNull(attrs.get("error.type"));
        assertNull(attrs.get("http.request.resend_count"));

        assertEquals(1L, f.zabbix("gen_ai.client.operation.calls[chat,openai,gpt-x]"));
        assertEquals(12L, f.zabbix("gen_ai.client.token.count[chat,openai,gpt-x,input]"));
        assertEquals(7L, f.zabbix("gen_ai.client.token.count[chat,openai,gpt-x,output]"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aRetriedCallStaysOneSpanWithAResendCount() {
        start();
        ChatModel model = chat(wire(500, 200), "gpt-default", reply(12, 7));

        Map<String, Object> attrs = clientSpan(() -> model.call(prompt(null)));

        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1L, f.zabbix("gen_ai.client.operation.calls[]"));
    }

    @Test
    public void theConvenienceOverloadIsOneSpanWithTheDefaultModel() {
        start();
        ChatModel model = chat(wire(200), "gpt-default", reply(1, 1));

        Map<String, Object> attrs = clientSpan(() -> assertEquals("reply", model.call("SECRET")));

        assertEquals("gpt-default", attrs.get("gen_ai.request.model"));
        assertEquals(1L, f.zabbix("gen_ai.client.operation.calls[]"));
    }

    @Test
    public void aDecoratorIsOneSpanUnderTheDecoratorsName() {
        start();
        ChatModel model = (ChatModel) f.instantiate("com.example.ai.CachingChatModel",
            chat(wire(200), "gpt-default", reply(3, 4)));

        Map<String, Object> attrs = clientSpan(() -> model.call(prompt("gpt-x")));

        assertEquals("caching", attrs.get("gen_ai.provider.name"));
        assertEquals("3", String.valueOf(attrs.get("gen_ai.usage.input_tokens")));
        assertEquals(1L, f.zabbix("gen_ai.client.operation.calls[]"));
        assertEquals(3L, f.zabbix("gen_ai.client.token.count[chat,caching,gpt-x,input]"));
    }

    @Test
    public void aCountOfZeroIsNotReported() {
        start();
        ChatModel model = chat(wire(200), "gpt-x", reply(0, 0));

        assertNoTokens(clientSpan(() -> model.call(prompt(null))));

        assertEquals(1L, f.zabbix("gen_ai.client.operation.calls[chat,openai,gpt-x]"));
        assertEquals(0L, f.zabbix("gen_ai.client.token.count[]"));
    }

    @Test
    public void missingOrThrowingMetadataLeavesTheAttributesOut() {
        start();
        List<Supplier<ChatResponse>> replies = new ArrayList<Supplier<ChatResponse>>();
        replies.add(() -> null);
        replies.add(() -> new ChatResponse(null, null));
        replies.add(() -> ChatResponse.of(null, null, null));
        replies.add(() -> ChatResponse.of("", new Usage(null, null), ""));
        for (Supplier<ChatResponse> r : replies) {
            ChatModel model = chat(wire(200), null, r);
            Map<String, Object> attrs = clientSpan(() -> model.call(prompt(null)));

            assertNoTokens(attrs);
            assertFalse(attrs.toString(), attrs.containsKey("gen_ai.request.model"));
            assertFalse(attrs.toString(), attrs.containsKey("gen_ai.response.model"));
            assertFalse(attrs.toString(), attrs.containsKey("gen_ai.response.finish_reasons"));
            assertEquals("chat", attrs.get("gen_ai.operation.name"));
        }
        assertEquals("a call without a model is still counted", 4L, f.zabbix("gen_ai.client.operation.calls[]"));
    }

    @Test
    public void anExceptionReachesTheCallerAndItsMessageIsNotRecorded() {
        start();
        IllegalStateException boom = new IllegalStateException("400 - {\"error\": \"SECRET prompt\"}");
        ChatModel model = chat(wire(400), "gpt-x", () -> {
            throw boom;
        });
        Throwable[] thrown = new Throwable[1];

        List<TraceRecord> spans = clientSpans(() -> {
            try {
                model.call(prompt(null));
            } catch (RuntimeException e) {
                thrown[0] = e;
            }
        });

        assertSame(boom, thrown[0]);
        assertEquals(1, spans.size());
        Map<String, Object> attrs = f.attrs(spans.get(0));
        assertEquals("java.lang.IllegalStateException", attrs.get("error.type"));
        assertFalse(attrs.toString(), attrs.toString().contains("SECRET"));
        assertFalse(attrs.toString(), attrs.containsKey("exception.message"));
        assertEquals("gpt-x", attrs.get("gen_ai.request.model"));
        assertTrue(spans.get(0).getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertEquals(1L, f.zabbix("gen_ai.client.operation.errors[chat,openai,gpt-x]"));
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    @Test
    public void aFailedCallsMessageIsInNoSpanWhenTheExceptionLeavesTheServlet() {
        start();
        IllegalStateException cause = new IllegalStateException("400 - SECRET prompt");
        IllegalArgumentException boom = new IllegalArgumentException("retries exhausted: SECRET prompt", cause);
        ChatModel model = chat(wire(400), "gpt-x", () -> {
            throw boom;
        });

        assertNoSecretWhenThrown(boom, () -> model.call(prompt(null)));
        assertNoSecretWhenThrown(null, () -> {
            try {
                model.call(prompt(null));
            } catch (RuntimeException e) {
                throw new UnsupportedOperationException("no answer: " + e.getMessage(), new RuntimeException(e));
            }
        });
        assertNoSecretWhenThrown(cause, () -> {
            try {
                model.call(prompt(null));
            } catch (RuntimeException e) {
                throw (RuntimeException) e.getCause();
            }
        });

        // the message of any other exception is still recorded
        assertEquals("other", serverAttrs(() -> {
            throw new IllegalStateException("other");
        }).get("exception.message"));
    }

    private void assertNoSecretWhenThrown(Throwable expected, Runnable body) {
        Throwable[] thrown = new Throwable[1];
        Map<String, Object> server = serverAttrs(() -> {
            try {
                body.run();
            } catch (RuntimeException e) {
                thrown[0] = e;
                throw e;
            }
        });
        if (expected != null) {
            assertSame(expected, thrown[0]);
        }
        assertEquals(f.spans().toString(), 2, f.spans().size());
        for (TraceRecord s : f.spans()) {
            assertFalse(f.attrs(s).toString(), f.attrs(s).toString().contains("SECRET"));
        }
        assertEquals(thrown[0].getClass().getName(), server.get("error.type"));
        assertFalse(server.toString(), server.containsKey("exception.message"));
        List<String> texts = recordedTexts();
        assertFalse(texts.toString(), texts.toString().contains("SECRET"));
        assertTrue(texts.toString(), texts.contains(thrown[0].getClass().getName() + ": null"));
    }

    /** Attributes of the server Span of a request whose servlet lets the body's exception out. */
    private Map<String, Object> serverAttrs(Runnable body) {
        try {
            clientSpans(body);
            fail("the servlet throws");
        } catch (RuntimeException e) {
            // the application's own
        }
        for (TraceRecord s : f.spans()) {
            if ("SERVER".equals(f.attrs(s).get("span.kind"))) {
                return f.attrs(s);
            }
        }
        throw new AssertionError("no server Span: " + f.spans());
    }

    /** A model call inside an OkHttp interceptor: the wire client's request is around it. */
    @Test
    public void aModelCallInAnOkHttpInterceptorHidesItsMessage() {
        f = HttpDispatchFixture.start(new String[]{"http", "libs/springai", "http/okhttp"});
        IllegalStateException boom = new IllegalStateException("400 - SECRET prompt");
        ChatModel model = chat(wire(400), "gpt-x", () -> {
            throw boom;
        });
        Request req = new Request("GET", "http://svc:8080/a");
        Interceptor asking = chain -> {
            model.call(prompt(null));
            return chain.proceed(chain.request());
        };
        Call call = (Call) f.instantiate("okhttp3.internal.connection.RealCall", req,
            new Response(req, 200, Protocol.HTTP_1_1), null, asking);

        assertHiddenInTheRequestAround(boom, () -> {
            try {
                call.execute();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** A model call inside a {@code RestTemplate} interceptor: an outer request of the model's own guard. */
    @Test
    public void aModelCallInARestTemplateInterceptorHidesItsMessage() {
        f = HttpDispatchFixture.start(new String[]{"http", "libs/springai", "http/spring-client"});
        IllegalStateException boom = new IllegalStateException("400 - SECRET prompt");
        ChatModel model = chat(wire(400), "gpt-x", () -> {
            throw boom;
        });
        ClientHttpRequest asking = new ClientHttpRequest() {
            private final HttpHeaders headers = new HttpHeaders();

            @Override
            public Object execute() {
                return model.call(prompt(null));
            }

            @Override
            public Object getHeaders() {
                return headers;
            }

            @Override
            public Object getMethod() {
                return "GET";
            }

            @Override
            public Object getURI() {
                return URI.create("http://svc:8080/a");
            }
        };
        ClientHttpRequest req = (ClientHttpRequest) f.instantiate(
            "org.springframework.http.client.InterceptingClientHttpRequest", asking, "http://svc:8080/a", "GET");

        assertHiddenInTheRequestAround(boom, () -> {
            try {
                req.execute();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /**
     * The exception leaves the servlet: the Spans are the server's and the one of the request around the call. No
     * attribute and no stored exception of them holds its message.
     */
    private void assertHiddenInTheRequestAround(RuntimeException boom, Runnable body) {
        assertNoSecretWhenThrown(boom, body);
        for (TraceRecord s : f.spans()) {
            assertEquals(f.attrs(s).toString(), boom.getClass().getName(), f.attrs(s).get("error.type"));
        }
        List<String> texts = recordedTexts();
        assertFalse(texts.toString(), texts.toString().contains("SECRET"));
        assertTrue(texts.toString(), texts.contains(boom.getClass().getName() + ": null"));
    }

    @Test
    public void noRecordHoldsTheMessageOfASpringAiException() {
        start();
        assertMessageIsInNoRecord();
    }

    @Test
    public void noRecordHoldsTheMessageOfASpringAiExceptionWithAiOff() {
        start("ai.instrument", "no");
        assertMessageIsInNoRecord();
    }

    @Test
    public void anEmptyExcludeListRecordsTheMessageOfASpringAiException() {
        start("ai.instrument", "no", "tracer.exception.message.exclude", "");
        NonTransientAiException boom = new NonTransientAiException("400 - SECRET prompt");
        ChatModel model = chat(wire(400), "gpt-x", () -> {
            throw boom;
        });

        Map<String, Object> server = serverAttrs(() -> model.call(prompt(null)));

        assertEquals("400 - SECRET prompt", server.get("exception.message"));
        assertTrue(recordedTexts().toString(),
            recordedTexts().contains(NonTransientAiException.class.getName() + ": 400 - SECRET prompt"));
    }

    /** The exception leaves the servlet itself, wrapped, and unwrapped from a wrapper. */
    private void assertMessageIsInNoRecord() {
        NonTransientAiException boom = new NonTransientAiException("400 - SECRET prompt");
        ChatModel model = chat(wire(400), "gpt-x", () -> {
            throw boom;
        });
        ChatModel wrapping = chat(wire(400), "gpt-x", () -> {
            throw new IllegalStateException("retries exhausted: SECRET prompt", boom);
        });

        assertNoSecretInAnyRecord(() -> model.call(prompt(null)));
        assertNoSecretInAnyRecord(() -> {
            try {
                model.call(prompt(null));
            } catch (RuntimeException e) {
                throw new UnsupportedOperationException("no answer: " + e.getMessage(), new RuntimeException(e));
            }
        });
        assertNoSecretInAnyRecord(() -> {
            try {
                wrapping.call(prompt(null));
            } catch (IllegalStateException e) {
                throw (RuntimeException) e.getCause();
            }
        });
    }

    private void assertNoSecretInAnyRecord(Runnable body) {
        serverAttrs(body);

        List<String> texts = recordedTexts();
        assertFalse(texts.toString(), texts.toString().contains("SECRET"));
        // else the walk proves nothing
        assertTrue(texts.toString(), texts.contains(NonTransientAiException.class.getName() + ": null"));
    }

    /**
     * The attributes and the stored exceptions (as {@code <class>: <message>}, causes included) of every submitted
     * record and of all of its Call Tree.
     */
    private List<String> recordedTexts() {
        List<String> ret = new ArrayList<String>();
        for (TraceRecord s : f.spans()) {
            addTexts(s, ret);
        }
        return ret;
    }

    private void addTexts(TraceRecord record, List<String> ret) {
        ret.add(f.attrs(record).toString());
        for (SymbolicException e = (SymbolicException) record.getException(); e != null; e = e.getCause()) {
            ret.add(f.fixture().symbols().symbolName(e.getClassId()) + ": " + e.getMessage());
        }
        for (int i = 0; i < record.numChildren(); i++) {
            addTexts(record.getChild(i), ret);
        }
    }

    // embeddings

    @Test
    public void anEmbeddingCallHasNoOutputTokensAndNoFinishReason() {
        start();
        EmbeddingResponse r = new EmbeddingResponse(new EmbeddingResponseMetadata("emb-x-1", new Usage(5, 5)));
        EmbeddingModel model = embedding("emb-default", () -> r);

        Map<String, Object> attrs = clientSpan(() ->
            assertSame(r, model.call(new EmbeddingRequest(new EmbeddingOptions("emb-x")))));

        assertEquals("embeddings", attrs.get("gen_ai.operation.name"));
        assertEquals("openai", attrs.get("gen_ai.provider.name"));
        assertEquals("emb-x", attrs.get("gen_ai.request.model"));
        assertEquals("emb-x-1", attrs.get("gen_ai.response.model"));
        assertEquals("5", String.valueOf(attrs.get("gen_ai.usage.input_tokens")));
        assertFalse(attrs.containsKey("gen_ai.usage.output_tokens"));
        assertFalse(attrs.containsKey("gen_ai.response.finish_reasons"));
        assertEquals("http://svc:81/v1/embeddings", attrs.get("url.full"));
        assertEquals(1L, f.zabbix("gen_ai.client.operation.calls[embeddings,openai,emb-x]"));
        assertEquals(5L, f.zabbix("gen_ai.client.token.count[embeddings,openai,emb-x,input]"));
        assertEquals(5L, f.zabbix("gen_ai.client.token.count[]"));
    }

    @Test
    public void theDefaultEmbeddingModelComesFromAPrivateFieldOrFromGetOptions() {
        start();
        EmbeddingResponse r = new EmbeddingResponse(new EmbeddingResponseMetadata("m", new Usage(5, 0)));
        EmbeddingModel v1 = embedding("emb-1", () -> r);
        EmbeddingModel v2 = (EmbeddingModel) f.instantiate("com.example.ai.OllamaEmbeddingModel",
            new EmbeddingOptions("emb-2"), (Supplier<EmbeddingResponse>) () -> r);

        assertEquals("emb-1", clientSpan(() -> v1.embed("SECRET")).get("gen_ai.request.model"));
        Map<String, Object> attrs = clientSpan(() -> v2.embed("SECRET"));
        assertEquals("emb-2", attrs.get("gen_ai.request.model"));
        assertEquals("ollama", attrs.get("gen_ai.provider.name"));
        assertFalse("a model without HTTP has no URL: " + attrs, attrs.containsKey("url.full"));
        assertEquals("a model without HTTP is no HTTP request", 1L, f.zabbix("http.client.calls[]"));
        assertEquals(2L, f.zabbix("gen_ai.client.operation.calls[]"));
    }

    // switch

    @Test
    public void aiOffRegistersNoProbeAndNoMetric() {
        start("ai.instrument", "no");
        ChatModel model = chat(wire(200), "gpt-x", reply(1, 1));

        Map<String, Object> attrs = clientSpan(() -> model.call(prompt(null)));

        assertFalse(f.fixture().sdefs().containsKey("SPRING_AI_CHAT"));
        assertFalse(f.fixture().sdefs().containsKey("SPRING_AI_EMBEDDING"));
        assertFalse(f.fixture().sdefs().containsKey("SPRING_AI_ERROR"));
        assertNull(f.fixture().agent().getMetricStore().find("gen_ai.client.operation.duration"));
        assertNull(f.fixture().agent().getMetricStore().find("gen_ai.client.token.usage"));
        assertEquals("the wire client's own Span", "http://svc:81/v1/chat/completions", attrs.get("url.full"));
        for (String k : attrs.keySet()) {
            assertFalse(k, k.startsWith("gen_ai."));
        }
    }
}
