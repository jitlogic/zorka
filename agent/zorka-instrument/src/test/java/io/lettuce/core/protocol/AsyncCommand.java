package io.lettuce.core.protocol;

import io.lettuce.core.RedisCommandExecutionException;
import io.lettuce.core.output.CommandOutput;

import java.util.concurrent.CompletableFuture;

/** The command of the sync and async APIs: an error reply ends it through {@code complete()}. */
public class AsyncCommand extends CompletableFuture<Object> implements RedisCommand {

    private final RedisCommand command;

    public AsyncCommand(RedisCommand command) {
        this.command = command;
    }

    @Override
    public CommandOutput getOutput() {
        return command.getOutput();
    }

    @Override
    public void complete() {
        if (getOutput().hasError()) {
            Throwable t = new RedisCommandExecutionException(getOutput().getError());
            super.completeExceptionally(t);
            command.completeExceptionally(t);
        } else {
            super.complete("OK");
            command.complete();
        }
    }

    @Override
    public boolean completeExceptionally(Throwable t) {
        command.completeExceptionally(t);
        return super.completeExceptionally(t);
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        command.cancel();
        return super.cancel(mayInterruptIfRunning);
    }

    @Override
    public void cancel() {
        cancel(true);
    }

    @Override
    public ProtocolKeyword getType() {
        return command.getType();
    }
}
