package org.springframework.ai.chat.metadata;

import org.springframework.ai.Guarded;

/** Test fixture under Spring AI's name. */
public class ChatResponseMetadata extends Guarded {

    private final String model;
    private final Usage usage;

    public ChatResponseMetadata(String model, Usage usage) {
        this.model = model;
        this.usage = usage;
    }

    public String getModel() {
        return model;
    }

    public Usage getUsage() {
        return usage;
    }
}
