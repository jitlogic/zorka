package org.neo4j.driver.internal.spi;

import org.neo4j.driver.internal.BoltServerAddress;

/** Test stub. */
public interface Connection {

    BoltServerAddress serverAddress();
}
