package redis.clients.jedis;

public class CommandObject<T> {

    private final CommandArguments arguments;

    public CommandObject(CommandArguments arguments) {
        this.arguments = arguments;
    }

    public CommandArguments getArguments() {
        return arguments;
    }
}
