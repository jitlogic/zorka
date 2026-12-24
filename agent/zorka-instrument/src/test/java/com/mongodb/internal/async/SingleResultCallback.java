package com.mongodb.internal.async;

/** Test stub named as the driver's callback. */
public interface SingleResultCallback<T> {
    void onResult(T result, Throwable t);
}
