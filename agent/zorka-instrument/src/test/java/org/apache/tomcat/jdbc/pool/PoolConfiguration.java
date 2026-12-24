package org.apache.tomcat.jdbc.pool;

/** Fake of Tomcat JDBC's pool settings. */
public interface PoolConfiguration {

    String getName();

    int getMaxActive();

    int getMaxIdle();

    int getMinIdle();
}
