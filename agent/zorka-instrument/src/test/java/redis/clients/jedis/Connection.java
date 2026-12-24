package redis.clients.jedis;

import redis.clients.jedis.commands.ProtocolCommand;

/** The overloads of {@code executeCommand} nest, as in 4.3. */
public class Connection {

    private final JedisSocketFactory socketFactory;
    /** Thrown by the next reads. */
    public RuntimeException failure;

    public Connection(JedisSocketFactory socketFactory) {
        this.socketFactory = socketFactory;
    }

    @SuppressWarnings("unchecked")
    public <T> T executeCommand(CommandObject<T> command) {
        return (T) executeCommand(command.getArguments());
    }

    public Object executeCommand(CommandArguments arguments) {
        sendCommand(arguments.getCommand());
        return getOne();
    }

    public Object executeCommand(ProtocolCommand command) {
        return executeCommand(new CommandArguments(command));
    }

    public void sendCommand(ProtocolCommand command) {
    }

    public Object getOne() {
        if (failure != null) {
            throw failure;
        }
        return "OK";
    }
}
