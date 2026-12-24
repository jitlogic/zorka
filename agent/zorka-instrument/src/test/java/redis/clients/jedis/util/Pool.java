package redis.clients.jedis.util;

import org.apache.commons.pool2.impl.GenericObjectPool;
import redis.clients.jedis.exceptions.JedisException;

import java.util.NoSuchElementException;

public class Pool<T> extends GenericObjectPool<T> {

    /** Chains to the other constructor, as one of 8.0 does. */
    public Pool(int maxTotal) {
        this(maxTotal, null);
    }

    public Pool(int maxTotal, String jmxName) {
        super(maxTotal, jmxName);
    }

    /** Counts the borrowed objects, and has none to give beyond the maximum. */
    @Override
    public T borrowObject() throws Exception {
        T object = super.borrowObject();
        if (numActive >= getMaxTotal()) {
            throw new NoSuchElementException("Timeout waiting for idle object");
        }
        numActive++;
        numIdle = Math.max(0, numIdle - 1);
        return object;
    }

    public void returnObject(T object) {
        numActive--;
        numIdle++;
    }

    public T getResource() {
        try {
            return borrowObject();
        } catch (JedisException e) {
            throw e;
        } catch (Exception e) {
            throw new JedisException("Could not get a resource from the pool", e);
        }
    }
}
