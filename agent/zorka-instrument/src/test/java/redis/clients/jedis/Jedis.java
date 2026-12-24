package redis.clients.jedis;

/** Data commands go through {@code executeCommand}; the listed ones send and read for themselves. */
public class Jedis {

    protected final Connection connection;

    public Jedis(Connection connection) {
        this.connection = connection;
    }

    public Connection getConnection() {
        return connection;
    }

    private Object direct(String name) {
        connection.sendCommand(new Keyword(name));
        return connection.getOne();
    }

    public Object get(String key) {
        return connection.executeCommand(new CommandObject<Object>(
            new CommandArguments(new Keyword("GET")).add(key)));
    }

    public Object ping() {
        return direct("PING");
    }

    public Object ping(String message) {
        return direct("PING");
    }

    public Object select(int db) {
        return direct("SELECT");
    }

    public Object publish(String channel, String message) {
        return direct("PUBLISH");
    }

    public Object watch(String... keys) {
        return direct("WATCH");
    }

    public Object unwatch() {
        return direct("UNWATCH");
    }

    public Object flushDB() {
        return direct("FLUSHDB");
    }

    public Object flushAll() {
        return direct("FLUSHALL");
    }

    public Object dbSize() {
        return direct("DBSIZE");
    }

    public Object info() {
        return direct("INFO");
    }

    public Object echo(String text) {
        return direct("ECHO");
    }
}
