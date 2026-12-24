package com.mongodb;

/** Test stub named as the driver's exception for a failed command. */
public class MongoCommandException extends MongoServerException {

    public MongoCommandException(int code, String message) {
        super(code, message);
    }
}
