package redis.clients.jedis;

import redis.clients.jedis.commands.ProtocolCommand;

import java.nio.charset.StandardCharsets;

/** A command keyword, as {@code Protocol.Command} and the module commands ({@code FT.SEARCH}) are. */
public class Keyword implements ProtocolCommand {

    private final byte[] raw;

    public Keyword(String name) {
        this.raw = name.getBytes(StandardCharsets.US_ASCII);
    }

    @Override
    public byte[] getRaw() {
        return raw;
    }
}
