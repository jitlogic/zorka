package redis.clients.jedis;

import redis.clients.jedis.commands.ProtocolCommand;

import java.util.ArrayList;
import java.util.List;

/** The command and its arguments, keys and values included; the Probes read only the command. */
public class CommandArguments {

    private final ProtocolCommand command;
    private final List<String> arguments = new ArrayList<String>();

    public CommandArguments(ProtocolCommand command) {
        this.command = command;
    }

    public CommandArguments add(String argument) {
        arguments.add(argument);
        return this;
    }

    public ProtocolCommand getCommand() {
        return command;
    }
}
