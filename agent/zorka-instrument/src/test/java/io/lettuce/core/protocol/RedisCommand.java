package io.lettuce.core.protocol;

import io.lettuce.core.output.CommandOutput;

public interface RedisCommand {

    CommandOutput getOutput();

    void complete();

    boolean completeExceptionally(Throwable t);

    void cancel();

    ProtocolKeyword getType();
}
