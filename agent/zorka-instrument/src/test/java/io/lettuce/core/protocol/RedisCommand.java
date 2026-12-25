package io.lettuce.core.protocol;

import io.lettuce.core.output.CommandOutput;

public interface RedisCommand {

    CommandOutput getOutput();

    void complete();

    boolean completeExceptionally(Throwable t);

    void cancel();

    /** Completed, failed or cancelled: the client writes such a command no more. */
    boolean isDone();

    ProtocolKeyword getType();
}
