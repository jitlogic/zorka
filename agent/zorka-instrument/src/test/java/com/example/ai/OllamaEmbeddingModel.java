package com.example.ai;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.function.Supplier;

/** Instrumented fixture: a model in the shape of 2.x ({@code getOptions()}), in process (no HTTP). */
public class OllamaEmbeddingModel implements EmbeddingModel {

    private final EmbeddingOptions defaults;
    private final Supplier<EmbeddingResponse> reply;

    public OllamaEmbeddingModel(EmbeddingOptions defaults, Supplier<EmbeddingResponse> reply) {
        this.defaults = defaults;
        this.reply = reply;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        return reply.get();
    }

    public EmbeddingOptions getOptions() {
        return defaults;
    }
}
