package io.lettuce.core;

import io.lettuce.core.protocol.RedisCommand;
import io.lettuce.core.protocol.TracedCommand;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/** Writes commands; {@link #written} holds what the channel would complete: the outermost wrappers. */
public class RedisChannelHandler {

    public final List<RedisCommand> written = new ArrayList<RedisCommand>();
    /** Wrap commands in {@code TracedCommand} before writing them. */
    public boolean tracing;
    /** Runs inside {@code write}. */
    public Consumer<RedisCommand> onWrite;

    protected RedisCommand dispatch(RedisCommand command) {
        write(command);
        return command;
    }

    protected Collection<RedisCommand> dispatch(Collection<? extends RedisCommand> commands) {
        List<RedisCommand> ret = new ArrayList<RedisCommand>();
        for (RedisCommand c : commands) {
            write(c);
            ret.add(c);
        }
        return ret;
    }

    private void write(RedisCommand command) {
        RedisCommand c = tracing ? new TracedCommand(command) : command;
        written.add(c);
        if (onWrite != null) {
            onWrite.accept(c);
        }
    }
}
