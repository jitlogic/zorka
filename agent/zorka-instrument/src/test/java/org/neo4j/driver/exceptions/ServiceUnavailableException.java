package org.neo4j.driver.exceptions;

/** Test stub: an exception the driver makes itself. */
public class ServiceUnavailableException extends Neo4jException {

    private static final long serialVersionUID = 1L;

    public ServiceUnavailableException(String message) {
        super("N/A", message);
    }
}
