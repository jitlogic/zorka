package org.springframework.ai.openai;

import com.example.http.Wire;
import org.springframework.ai.Guarded;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.HashMap;
import java.util.function.Supplier;

/**
 * Test fixture under Spring AI's name, instrumented by the agent: the shape of 1.x, whose default options are only a
 * private field.
 */
public class OpenAiEmbeddingModel extends Guarded implements EmbeddingModel {

    public static final String URL = "http://svc:81/v1/embeddings";

    private final Wire wire;
    private final EmbeddingOptions defaultOptions;
    private final Supplier<EmbeddingResponse> reply;

    public OpenAiEmbeddingModel(Wire wire, EmbeddingOptions defaultOptions, Supplier<EmbeddingResponse> reply) {
        this.wire = wire;
        this.defaultOptions = defaultOptions;
        this.reply = reply;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        if (wire != null) {
            wire.send(new HashMap<String, String>(), URL);
        }
        return reply.get();
    }
}
