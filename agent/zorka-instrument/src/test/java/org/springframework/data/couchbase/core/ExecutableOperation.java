package org.springframework.data.couchbase.core;

/** Stands for the fluent interfaces of the template's operations: one terminal call that runs the SDK calls given. */
public interface ExecutableOperation {

    void one(Runnable sdkCalls);
}
