package org.neo4j.driver.exceptions;

/** Test stub: the status code is {@code N/A} for the driver's own exceptions. */
public class Neo4jException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String code;

    public Neo4jException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
