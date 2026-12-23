package org.springframework.ai.embedding;

import org.springframework.ai.Guarded;
import org.springframework.ai.chat.metadata.Usage;

/** Test fixture under Spring AI's name. */
public class EmbeddingResponseMetadata extends Guarded {

    private final String model;
    private final Usage usage;

    public EmbeddingResponseMetadata(String model, Usage usage) {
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
