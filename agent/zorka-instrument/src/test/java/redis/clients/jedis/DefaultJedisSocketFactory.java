package redis.clients.jedis;

public class DefaultJedisSocketFactory implements JedisSocketFactory {

    private volatile HostAndPort hostAndPort;

    public DefaultJedisSocketFactory(HostAndPort hostAndPort) {
        this.hostAndPort = hostAndPort;
    }
}
