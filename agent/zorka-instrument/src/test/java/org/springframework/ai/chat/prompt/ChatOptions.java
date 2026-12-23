package org.springframework.ai.chat.prompt;

import org.springframework.ai.Guarded;

/** Test fixture under Spring AI's name. */
public class ChatOptions extends Guarded {

    private final String model;

    public ChatOptions(String model) {
        this.model = model;
    }

    public String getModel() {
        return model;
    }

    public Object getToolCallbacks() {
        throw content("ChatOptions.getToolCallbacks");
    }
}
