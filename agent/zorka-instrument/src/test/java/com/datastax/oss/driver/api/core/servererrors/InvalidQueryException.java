package com.datastax.oss.driver.api.core.servererrors;

/** Test stub named as the Cassandra java-driver's error for an invalid query. */
public class InvalidQueryException extends RuntimeException {
    public InvalidQueryException(String message) {
        super(message);
    }
}
