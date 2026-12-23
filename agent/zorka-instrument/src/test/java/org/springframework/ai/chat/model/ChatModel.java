package org.springframework.ai.chat.model;

import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.Model;

/** Test fixture under Spring AI's name, with its convenience overload. */
public interface ChatModel extends Model<Prompt, ChatResponse> {

    @Override
    ChatResponse call(Prompt prompt);

    default String call(String message) {
        call(new Prompt(message, null));
        return "reply";
    }
}
