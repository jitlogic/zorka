package com.mongodb;

/** Test stub named as the driver's base exception. */
public class MongoException extends RuntimeException {

    private final int code;

    public MongoException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
