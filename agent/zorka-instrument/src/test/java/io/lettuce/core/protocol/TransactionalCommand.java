package io.lettuce.core.protocol;

/** What {@code preProcessCommand} makes of a command dispatched between {@code MULTI} and {@code EXEC}. */
public class TransactionalCommand extends AsyncCommand {

    public TransactionalCommand(RedisCommand command) {
        super(command);
    }
}
