package io.lettuce.core.protocol;

import io.lettuce.core.output.CommandOutput;

/** Delegates every terminal method to the wrapped command. */
public class CommandWrapper implements RedisCommand {

    protected final RedisCommand command;

    public CommandWrapper(RedisCommand command) {
        this.command = command;
    }

    @Override
    public CommandOutput getOutput() {
        return command.getOutput();
    }

    @Override
    public void complete() {
        command.complete();
    }

    @Override
    public boolean completeExceptionally(Throwable t) {
        return command.completeExceptionally(t);
    }

    @Override
    public void cancel() {
        command.cancel();
    }

    @Override
    public boolean isDone() {
        return command.isDone();
    }

    @Override
    public ProtocolKeyword getType() {
        return command.getType();
    }
}
