package org.springframework.ai.embedding;

import org.springframework.ai.Guarded;

/** Test fixture under Spring AI's name. */
public class EmbeddingOptions extends Guarded {

    private final String model;

    public EmbeddingOptions(String model) {
        this.model = model;
    }

    public String getModel() {
        return model;
    }
}
