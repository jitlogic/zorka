package com.mongodb.internal.connection;

/** What a test puts in the place of the network of {@link InternalStreamConnection}. */
public class Wire {

    /** The reply of a sync command; throws for a failed one. */
    public Object reply(CommandMessage message) {
        return "ok";
    }

    /** Runs inside {@code sendAndReceiveAsync} before the sender is made. */
    public void encode(CommandMessage message) {
    }

    /** An async command has been sent; the test ends {@code sender} when it likes. */
    public void sent(CommandMessage message, CommandEventSender sender) {
    }
}
