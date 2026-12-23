package org.springframework.ai.embedding;

import org.springframework.ai.Guarded;

/** Test fixture under Spring AI's name. */
public class EmbeddingRequest extends Guarded {

    private final EmbeddingOptions options;

    public EmbeddingRequest(EmbeddingOptions options) {
        this.options = options;
    }

    public EmbeddingOptions getOptions() {
        return options;
    }

    public Object getInstructions() {
        throw content("EmbeddingRequest.getInstructions");
    }
}
