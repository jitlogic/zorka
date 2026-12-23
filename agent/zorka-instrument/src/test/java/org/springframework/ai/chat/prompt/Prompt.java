package org.springframework.ai.chat.prompt;

import org.springframework.ai.Guarded;

/** Test fixture under Spring AI's name. */
public class Prompt extends Guarded {

    private final ChatOptions options;

    public Prompt(String contents, ChatOptions options) {
        this.options = options;
    }

    public ChatOptions getOptions() {
        return options;
    }

    public Object getInstructions() {
        throw content("Prompt.getInstructions");
    }

    public String getContents() {
        throw content("Prompt.getContents");
    }
}
