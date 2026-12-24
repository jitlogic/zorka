package redis.clients.jedis;

import redis.clients.jedis.util.Pool;

public class JedisPool extends Pool<Jedis> {

    public JedisPool(int maxTotal) {
        super(maxTotal);
    }

    public JedisPool(int maxTotal, String jmxName) {
        super(maxTotal, jmxName);
    }
}
