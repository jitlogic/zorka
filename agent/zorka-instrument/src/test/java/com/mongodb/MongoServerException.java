package com.mongodb;

/** Test stub named as the driver's exception for an error the server answered; the answer is in its message. */
public abstract class MongoServerException extends MongoException {

    public MongoServerException(int code, String message) {
        super(code, message);
    }
}
