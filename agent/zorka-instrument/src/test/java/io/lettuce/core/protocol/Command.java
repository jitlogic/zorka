package io.lettuce.core.protocol;

import io.lettuce.core.output.CommandOutput;

/** The innermost command: it holds keys and values, which the Probes never read. */
public class Command implements RedisCommand {

    private final ProtocolKeyword type;
    private final CommandOutput output = new CommandOutput();
    private final String[] args;
    private volatile boolean done;

    public Command(ProtocolKeyword type, String... args) {
        this.type = type;
        this.args = args;
    }

    public String[] getArgs() {
        return args;
    }

    @Override
    public CommandOutput getOutput() {
        return output;
    }

    @Override
    public void complete() {
        done = true;
    }

    @Override
    public boolean completeExceptionally(Throwable t) {
        done = true;
        return true;
    }

    @Override
    public void cancel() {
        done = true;
    }

    @Override
    public boolean isDone() {
        return done;
    }

    @Override
    public ProtocolKeyword getType() {
        return type;
    }
}
