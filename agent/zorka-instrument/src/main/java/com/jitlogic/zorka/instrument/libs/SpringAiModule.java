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
package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.lang.reflect.Proxy;
import java.util.Locale;
import java.util.Map;

/**
 * Spring AI 1.0–2.1 model calls (Module {@code libs/springai}, Probe Group {@code ai}): {@code SPRING_AI_CHAT}
 * ({@code ChatModel.call(Prompt)}) and {@code SPRING_AI_EMBEDDING} ({@code EmbeddingModel.call(EmbeddingRequest)}) are
 * outer client begin points (guard {@code http.client}) without a carrier. The outermost call is the one {@code http}
 * client Span with the {@code gen_ai.*} attributes; the HTTP client beneath gives it URL and status, injects the trace
 * context and counts re-sends.
 *
 * <p>A model call made inside another client request (an OkHttp or {@code RestTemplate} interceptor) is no request of
 * its own, and under an outer one (guard {@code http.client}) neither Probe runs. {@code SPRING_AI_ERROR} hooks the
 * same methods without a guard and on a throw only: it keeps the message out of every record.</p>
 *
 * <p><b>Privacy.</b> A Spring AI object is reached only through the getter paths of the {@code format} processors
 * below. Prompts, replies, embeddings, tool definitions and the provider's native usage are never read, and the
 * message of a provider's exception (it may quote the request) is not recorded.</p>
 *
 * <p>{@code stream(Prompt)} has no Probe: its result arrives on other threads through a {@code Flux}, which a Probe
 * may not wrap.</p>
 */
public class SpringAiModule extends AgentModule {

    /** Probe Group of the Spring AI Probes. */
    public static final String GROUP = "ai";

    static final String OPERATION = "gen_ai.operation.name";
    static final String PROVIDER = "gen_ai.provider.name";
    static final String REQUEST_MODEL = "gen_ai.request.model";
    static final String RESPONSE_MODEL = "gen_ai.response.model";
    static final String INPUT_TOKENS = "gen_ai.usage.input_tokens";
    static final String OUTPUT_TOKENS = "gen_ai.usage.output_tokens";
    static final String FINISH_REASONS = "gen_ai.response.finish_reasons";
    static final String TOKEN_TYPE = "gen_ai.token.type";

    /** Provider of a model whose class name tells nothing. */
    static final String OTHER = "_OTHER";

    private static final String CHAT = "org.springframework.ai.chat.";
    private static final String EMBEDDING = "org.springframework.ai.embedding.";

    private static final String F_THIS = "THIS";
    private static final String F_AI_REQ = "AI_REQ";
    private static final String F_AI_RSP = "AI_RSP";
    private static final String F_OP = "AI_OP";
    private static final String F_PROVIDER = "AI_PROVIDER";
    private static final String F_REQ_MODEL = "AI_REQ_MODEL";
    private static final String F_RSP_MODEL = "AI_RSP_MODEL";
    private static final String F_INPUT = "AI_INPUT";
    private static final String F_OUTPUT = "AI_OUTPUT";
    private static final String F_FINISH = "AI_FINISH";

    /** Class name prefix of a model, and its {@code gen_ai.provider.name}. */
    private static final String[][] PROVIDERS = {
        {"OpenAi", "openai"}, {"AzureOpenAi", "azure.ai.openai"}, {"Anthropic", "anthropic"},
        {"Bedrock", "aws.bedrock"}, {"VertexAi", "gcp.vertex_ai"}, {"GoogleGenAi", "gcp.gen_ai"},
        {"MistralAi", "mistral_ai"}, {"DeepSeek", "deepseek"}
    };

    private final Spy spy;
    private final HttpModule http;
    private final CallMetric duration;
    private final CounterMetric tokens;

    public SpringAiModule(ModuleContext ctx) {
        super(ctx);
        spy = ctx.spy();
        http = ctx.require(HttpModule.class);
        ProbeGroup group = ctx.group(GROUP);
        duration = group.metrics().call("gen_ai.client.operation.duration", "s", "gen_ai.client.operation",
            OPERATION, PROVIDER, REQUEST_MODEL);
        tokens = group.metrics().counter("gen_ai.client.token.usage", "{token}", "gen_ai.client.token",
            OPERATION, PROVIDER, REQUEST_MODEL, TOKEN_TYPE);

        SpyMatcher chat = call(CHAT + "model.ChatModel", CHAT + "prompt.Prompt", CHAT + "model.ChatResponse");
        SpyMatcher embedding = call(EMBEDDING + "EmbeddingModel", EMBEDDING + "EmbeddingRequest",
            EMBEDDING + "EmbeddingResponse");

        group.add(
            modelCall("SPRING_AI_CHAT", "chat", chat)
                .onReturn(spy.fetchRetVal(F_AI_RSP),
                    spy.format(F_RSP_MODEL, "${AI_RSP.metadata.model}"),
                    spy.format(F_INPUT, "${AI_RSP.metadata.usage.promptTokens}"),
                    spy.format(F_OUTPUT, "${AI_RSP.metadata.usage.completionTokens}"),
                    spy.format(F_FINISH, "${AI_RSP.result.metadata.finishReason}"),
                    clean(),
                    http.clientAttr(null, RESPONSE_MODEL, F_RSP_MODEL),
                    http.clientAttr(null, INPUT_TOKENS, F_INPUT),
                    http.clientAttr(null, OUTPUT_TOKENS, F_OUTPUT),
                    http.clientAttr(null, FINISH_REASONS, F_FINISH),
                    countTokens()),
            modelCall("SPRING_AI_EMBEDDING", "embeddings", embedding)
                .onReturn(spy.fetchRetVal(F_AI_RSP),
                    spy.format(F_RSP_MODEL, "${AI_RSP.metadata.model}"),
                    spy.format(F_INPUT, "${AI_RSP.metadata.usage.promptTokens}"),
                    clean(),
                    http.clientAttr(null, RESPONSE_MODEL, F_RSP_MODEL),
                    http.clientAttr(null, INPUT_TOKENS, F_INPUT),
                    countTokens()),
            spy.instrument("SPRING_AI_ERROR")
                .include(chat, embedding)
                .onError(spy.fetchError(HttpModule.F_EX), spy.put(HttpModule.F_HIDE_MESSAGE, true))
                .onSubmit(http.clientEnd()));
    }

    /** {@code call(request)} of every implementation of a model interface. */
    private SpyMatcher call(String iface, String request, String response) {
        return spy.byAnyInterfaceAndMethod(0, iface, "call", response, request, Spy.SM_NOARGS);
    }

    /** What both Probes share: the hook, the request attributes, the error, the end of the request and its metric. */
    private SpyDefinition modelCall(String name, String operation, SpyMatcher call) {
        return spy.instrument(name)
            .include(call)
            .guard(HttpModule.CLIENT_GUARD)
            .onEnter(spy.fetchArg(F_THIS, 0), spy.fetchArg(F_AI_REQ, 1),
                spy.put(F_OP, operation), spy.put(HttpModule.F_HIDE_MESSAGE, true),
                spy.put(HttpModule.F_HTTP_OPTIONAL, true), provider(),
                spy.format(F_REQ_MODEL,
                    "${AI_REQ.options.model|THIS.options.model|THIS.defaultOptions.model}"),
                clean(),
                http.clientBegin(null, null),
                http.clientAttr(null, OPERATION, F_OP),
                http.clientAttr(null, PROVIDER, F_PROVIDER),
                http.clientAttr(null, REQUEST_MODEL, F_REQ_MODEL))
            .onError(spy.fetchError(HttpModule.F_EX), spy.format(Spy.ERROR_TYPE, "${EX.class.name}"))
            .onSubmit(http.clientEnd(), spy.callStats(duration, "T", F_OP, F_PROVIDER, F_REQ_MODEL));
    }

    /** {@code AI_PROVIDER}: {@link #providerOf} the class of the model in {@code THIS}. */
    private static SpyProcessor provider() {
        return rec -> {
            Object model = rec.get(F_THIS);
            rec.put(F_PROVIDER, model == null || Proxy.isProxyClass(model.getClass()) ? OTHER
                : providerOf(model.getClass().getName()));
            return rec;
        };
    }

    /**
     * @return {@code gen_ai.provider.name} of a model class: by the prefix of its simple name, else the simple name in
     *         lower case without {@code ChatModel} or {@code EmbeddingModel}; {@code _OTHER} when nothing is left
     */
    static String providerOf(String className) {
        String s = className;
        int proxy = s.indexOf("$$");
        if (proxy >= 0) {
            s = s.substring(0, proxy);
        }
        s = s.substring(Math.max(s.lastIndexOf('.'), s.lastIndexOf('$')) + 1);
        for (String[] p : PROVIDERS) {
            if (s.startsWith(p[0])) {
                return p[1];
            }
        }
        s = s.replace("ChatModel", "").replace("EmbeddingModel", "").toLowerCase(Locale.ROOT);
        return s.isEmpty() ? OTHER : s;
    }

    /**
     * Turns what {@code format} made of a missing or unreadable value into null (the fields stay in the record, as the
     * metrics skip a record without a label field), the counts into numbers and the finish reason into lower case.
     * Spring AI fills a count the provider did not report with 0, so 0 is null too.
     */
    private static SpyProcessor clean() {
        return rec -> {
            text(rec, F_REQ_MODEL);
            text(rec, F_RSP_MODEL);
            count(rec, F_INPUT);
            count(rec, F_OUTPUT);
            String finish = text(rec, F_FINISH);
            if (finish != null) {
                rec.put(F_FINISH, finish.toLowerCase(Locale.ROOT));
            }
            return rec;
        };
    }

    private static String text(Map<String, Object> rec, String field) {
        Object v = rec.get(field);
        String s = v instanceof String ? ((String) v).trim() : "";
        s = s.isEmpty() || "null".equals(s) || s.startsWith("<ERR") ? null : s;
        rec.put(field, s);
        return s;
    }

    private static void count(Map<String, Object> rec, String field) {
        String s = text(rec, field);
        Long n = null;
        try {
            n = s != null ? Long.valueOf(s) : null;
        } catch (NumberFormatException e) {
            // no count
        }
        rec.put(field, n != null && n > 0 ? n : null);
    }

    /** Adds the counts of a finished call to {@code gen_ai.client.token.usage}. */
    private SpyProcessor countTokens() {
        return rec -> {
            add(rec, F_INPUT, "input");
            add(rec, F_OUTPUT, "output");
            return rec;
        };
    }

    private void add(Map<String, Object> rec, String field, String type) {
        Object n = rec.get(field);
        if (n instanceof Long) {
            tokens.add((Long) n, (String) rec.get(F_OP), (String) rec.get(F_PROVIDER), (String) rec.get(F_REQ_MODEL),
                type);
        }
    }
}
