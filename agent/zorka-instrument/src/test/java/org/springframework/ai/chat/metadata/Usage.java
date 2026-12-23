package org.springframework.ai.chat.metadata;

import org.springframework.ai.Guarded;

/** Test fixture under Spring AI's name; a null count is one whose getter throws. */
public class Usage extends Guarded {

    private final Integer promptTokens;
    private final Integer completionTokens;

    public Usage(Integer promptTokens, Integer completionTokens) {
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
    }

    public Integer getPromptTokens() {
        return count(promptTokens);
    }

    public Integer getCompletionTokens() {
        return count(completionTokens);
    }

    private static Integer count(Integer n) {
        if (n == null) {
            throw new UnsupportedOperationException("no usage");
        }
        return n;
    }

    public Object getNativeUsage() {
        throw content("Usage.getNativeUsage");
    }
}
