package org.springframework.ai.embedding;

import org.springframework.ai.Guarded;

/** Test fixture under Spring AI's name. */
public class EmbeddingResponse extends Guarded {

    private final EmbeddingResponseMetadata metadata;

    public EmbeddingResponse(EmbeddingResponseMetadata metadata) {
        this.metadata = metadata;
    }

    public EmbeddingResponseMetadata getMetadata() {
        return metadata;
    }

    public Object getResult() {
        throw content("EmbeddingResponse.getResult");
    }

    public Object getResults() {
        throw content("EmbeddingResponse.getResults");
    }
}
