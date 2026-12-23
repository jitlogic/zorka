package org.springframework.ai.openai;

import com.example.http.Wire;
import org.springframework.ai.Guarded;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.HashMap;
import java.util.function.Supplier;

/**
 * Test fixture under Spring AI's name, instrumented by the agent: one wire call, a second one after a status of 500 or
 * more (Spring AI's retry), then the reply. The default options are read through {@code getDefaultOptions()} (1.x).
 */
public class OpenAiChatModel extends Guarded implements ChatModel {

    public static final String URL = "http://svc:81/v1/chat/completions";

    private final Wire wire;
    private final ChatOptions defaults;
    private final Supplier<ChatResponse> reply;

    public OpenAiChatModel(Wire wire, ChatOptions defaults, Supplier<ChatResponse> reply) {
        this.wire = wire;
        this.defaults = defaults;
        this.reply = reply;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        if (wire != null && wire.send(new HashMap<String, String>(), URL) >= 500) {
            wire.send(new HashMap<String, String>(), URL);
        }
        return reply.get();
    }

    public ChatOptions getDefaultOptions() {
        return defaults;
    }
}
