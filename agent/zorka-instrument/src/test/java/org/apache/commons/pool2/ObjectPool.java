package org.apache.commons.pool2;

/** Fake of commons-pool2's interface: what {@code PoolingDataSource} of DBCP2 borrows from. */
public interface ObjectPool<T> {

    T borrowObject() throws Exception;
}
