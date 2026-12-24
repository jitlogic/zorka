package io.lettuce.core.protocol;

import io.lettuce.core.output.CommandOutput;

/** The innermost command: it holds keys and values, which the Probes never read. */
public class Command implements RedisCommand {

    private final ProtocolKeyword type;
    private final CommandOutput output = new CommandOutput();
    private final String[] args;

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
    }

    @Override
    public boolean completeExceptionally(Throwable t) {
        return true;
    }

    @Override
    public void cancel() {
    }

    @Override
    public ProtocolKeyword getType() {
        return type;
    }
}
