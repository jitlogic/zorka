package org.springframework.data.mongodb.core.messaging;

import java.util.function.Consumer;

/** Test stub named as the task that reads a cursor and calls the listener; it swallows the listener's exceptions. */
abstract class CursorReadingTask<T, R> implements Runnable {

    private final Iterable<Message<T, R>> events;
    private final Consumer<Message<T, R>> listener;
    private int errors;

    CursorReadingTask(Iterable<Message<T, R>> events, Consumer<Message<T, R>> listener) {
        this.events = events;
        this.listener = listener;
    }

    @Override
    public void run() {
        for (Message<T, R> m : events) {
            emitMessage(m);
        }
    }

    private void emitMessage(Message<T, R> message) {
        try {
            listener.accept(message);
        } catch (RuntimeException e) {
            errors++;
        }
    }

    int errors() {
        return errors;
    }
}
