package io.lettuce.core;

import io.lettuce.core.protocol.CommandWrapper;
import io.lettuce.core.protocol.RedisCommand;

/** The publisher of the reactive API. */
public class RedisPublisher {

    /** What is dispatched and completed for a subscription. */
    public static class SubscriptionCommand extends CommandWrapper {

        public SubscriptionCommand(RedisCommand command) {
            super(command);
        }
    }

    public static class RedisSubscription {

        private final RedisCommand command;
        private final RedisCommand subscriptionCommand;

        public RedisSubscription(RedisCommand command) {
            this.command = command;
            this.subscriptionCommand = new SubscriptionCommand(command);
        }

        public RedisCommand getSubscriptionCommand() {
            return subscriptionCommand;
        }

        /** As the client: the inner command is cancelled, not the wrapper that was dispatched. */
        public final void cancel() {
            command.cancel();
        }
    }
}
