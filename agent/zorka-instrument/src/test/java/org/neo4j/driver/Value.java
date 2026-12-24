package org.neo4j.driver;

/** Test stub of the driver's {@code Value}, the members the Probes read. */
public interface Value {

    Iterable<String> keys();

    Value get(String key);

    Object asObject();
}
