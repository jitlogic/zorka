package org.springframework.ai.chat.metadata;

import org.springframework.ai.Guarded;

/** Test fixture under Spring AI's name. */
public class ChatGenerationMetadata extends Guarded {

    private final String finishReason;

    public ChatGenerationMetadata(String finishReason) {
        this.finishReason = finishReason;
    }

    public String getFinishReason() {
        return finishReason;
    }
}
