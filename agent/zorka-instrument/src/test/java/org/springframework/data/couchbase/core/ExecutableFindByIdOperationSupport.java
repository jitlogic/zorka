package org.springframework.data.couchbase.core;

/** Fake of the {@code findById} operation: the class that runs it is nested and not public, as in Spring Data Couchbase. */
public class ExecutableFindByIdOperationSupport {

    public ExecutableOperation operation() {
        return new ExecutableFindByIdSupport();
    }

    static class ExecutableFindByIdSupport implements ExecutableOperation {

        @Override
        public void one(Runnable sdkCalls) {
            sdkCalls.run();
        }

        /** Fluent, but also public: it sends nothing. */
        public ExecutableOperation inCollection(String collection) {
            return this;
        }
    }
}
