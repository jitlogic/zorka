package org.springframework.ai.chat.model;

import org.springframework.ai.Guarded;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;

/** Test fixture under Spring AI's name. */
public class Generation extends Guarded {

    private final ChatGenerationMetadata metadata;

    public Generation(ChatGenerationMetadata metadata) {
        this.metadata = metadata;
    }

    public ChatGenerationMetadata getMetadata() {
        return metadata;
    }

    public Object getOutput() {
        throw content("Generation.getOutput");
    }
}
