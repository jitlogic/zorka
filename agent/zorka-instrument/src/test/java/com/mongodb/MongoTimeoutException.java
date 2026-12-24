package com.mongodb;

/** Test stub named as the driver's own timeout, which has a code below 0. */
public class MongoTimeoutException extends MongoException {

    public MongoTimeoutException(String message) {
        super(-3, message);
    }
}
