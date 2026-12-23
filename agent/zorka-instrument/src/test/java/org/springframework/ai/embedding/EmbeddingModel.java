package org.springframework.ai.embedding;

import org.springframework.ai.model.Model;

/** Test fixture under Spring AI's name, with its convenience overload. */
public interface EmbeddingModel extends Model<EmbeddingRequest, EmbeddingResponse> {

    @Override
    EmbeddingResponse call(EmbeddingRequest request);

    default float[] embed(String text) {
        call(new EmbeddingRequest(null));
        return new float[8];
    }
}
