package com.jitlogic.zorka.instrument.libs.springai;

import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.EmbeddingResponseMetadata;

import java.util.function.Supplier;

import static org.junit.Assert.*;

/**
 * Failures inside the {@code libs/springai} Probes, forced by getters that throw on every path the Probes read: the
 * model call runs and returns as without the agent, and no request stays open. The fault-injection kit
 * ({@code FaultInjectionUnitTest}) covers every processor with nulls, wrong types and hostile objects.
 */
public class SpringAiModuleFaultUnitTest {

    /** A response every getter of which throws. */
    private static final class HostileResponse extends ChatResponse {
        HostileResponse() {
            super(null, null);
        }

        @Override
        public ChatResponseMetadata getMetadata() {
            throw new IllegalStateException("metadata");
        }

        @Override
        public Generation getResult() {
            throw new IllegalStateException("result");
        }
    }

    private static final class HostilePrompt extends Prompt {
        HostilePrompt() {
            super(null, null);
        }

        @Override
        public ChatOptions getOptions() {
            throw new IllegalStateException("options");
        }
    }

    private static final class HostileOptions extends EmbeddingOptions {
        HostileOptions() {
            super(null);
        }

        @Override
        public String getModel() {
            throw new IllegalStateException("model");
        }
    }

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start() {
        f = HttpDispatchFixture.start(new String[]{"http", "libs/springai"});
    }

    private ChatModel chat(Supplier<ChatResponse> reply) {
        return (ChatModel) f.instantiate("org.springframework.ai.openai.OpenAiChatModel", null,
            new ChatOptions("m"), reply);
    }

    private void assertClosed(int spans) {
        assertEquals("the Probe ran", spans, f.spans().size());
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    @Test
    public void aThrowingResponseReachesTheCallerUnchanged() {
        start();
        ChatResponse r = new HostileResponse();

        assertSame(r, chat(() -> r).call(new Prompt("p", null)));

        assertClosed(1);
        assertEquals(1L, f.zabbix("gen_ai.client.operation.calls[chat,openai,m]"));
    }

    @Test
    public void aThrowingRequestReachesTheModel() {
        start();
        ChatResponse r = ChatResponse.of("m-1", new Usage(1, 1), "stop");
        assertSame(r, chat(() -> r).call(new HostilePrompt()));

        EmbeddingResponse e = new EmbeddingResponse(new EmbeddingResponseMetadata("m-1", new Usage(1, 0)));
        EmbeddingModel model = (EmbeddingModel) f.instantiate("org.springframework.ai.openai.OpenAiEmbeddingModel",
            null, new HostileOptions(), (Supplier<EmbeddingResponse>) () -> e);
        assertSame(e, model.call(new EmbeddingRequest(new HostileOptions())));

        assertClosed(2);
        assertEquals(2L, f.zabbix("gen_ai.client.operation.calls[]"));
    }

    @Test
    public void anExceptionWhoseAccessorsThrowReachesTheCaller() {
        start();
        FaultValues.HostileThrowable boom = new FaultValues.HostileThrowable();
        ChatModel model = chat(() -> {
            throw SpringAiModuleFaultUnitTest.<RuntimeException>sneaky(boom);
        });
        Throwable thrown = null;
        try {
            model.call(new Prompt("p", null));
        } catch (Throwable t) {
            thrown = t;
        }

        assertSame(boom, thrown);
        assertClosed(1);
        assertEquals("the Probe ran", 1L, f.zabbix("gen_ai.client.operation.errors[chat,openai,m]"));
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneaky(Throwable t) throws T {
        throw (T) t;
    }
}
