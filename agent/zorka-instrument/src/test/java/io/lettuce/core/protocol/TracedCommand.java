package io.lettuce.core.protocol;

/** What Boot 4's {@code LettuceObservation} makes {@code RedisChannelHandler.dispatch} write. */
public class TracedCommand extends CommandWrapper {

    public TracedCommand(RedisCommand command) {
        super(command);
    }
}
