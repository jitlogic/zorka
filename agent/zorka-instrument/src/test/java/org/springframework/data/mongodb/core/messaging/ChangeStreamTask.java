package org.springframework.data.mongodb.core.messaging;

import java.util.function.Consumer;

/** Test stub named as Spring Data MongoDB's task of its name; public for the scenarios. */
public class ChangeStreamTask extends CursorReadingTask<Object, Object> {

    public ChangeStreamTask(Iterable<Message<Object, Object>> events, Consumer<Message<Object, Object>> listener) {
        super(events, listener);
    }
}
