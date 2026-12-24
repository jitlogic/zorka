package org.apache.tomcat.jdbc.pool;

/** Fake of Tomcat JDBC's settings, with the real one's default name: a counter and a per-JVM hash. */
public class PoolProperties implements PoolConfiguration {

    private static int numbers;

    private String name = "Tomcat Connection Pool[" + (++numbers) + "-" + System.identityHashCode(this) + "]";

    @Override
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @Override
    public int getMaxActive() {
        return 20;
    }

    @Override
    public int getMaxIdle() {
        return 7;
    }

    @Override
    public int getMinIdle() {
        return 3;
    }
}
