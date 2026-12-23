package org.springframework.ai.chat.model;

import org.springframework.ai.Guarded;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;

/** Test fixture under Spring AI's name. */
public class ChatResponse extends Guarded {

    private final ChatResponseMetadata metadata;
    private final Generation result;

    public ChatResponse(ChatResponseMetadata metadata, Generation result) {
        this.metadata = metadata;
        this.result = result;
    }

    public static ChatResponse of(String model, Usage usage, String finishReason) {
        return new ChatResponse(new ChatResponseMetadata(model, usage),
            new Generation(new ChatGenerationMetadata(finishReason)));
    }

    public ChatResponseMetadata getMetadata() {
        return metadata;
    }

    public Generation getResult() {
        return result;
    }

    public Object getResults() {
        throw content("ChatResponse.getResults");
    }
}
