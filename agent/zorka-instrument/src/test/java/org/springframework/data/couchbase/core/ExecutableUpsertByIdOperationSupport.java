package org.springframework.data.couchbase.core;

/** Fake of the {@code upsertById} operation: the class that runs it is nested and not public, as in Spring Data Couchbase. */
public class ExecutableUpsertByIdOperationSupport {

    public ExecutableOperation operation() {
        return new ExecutableUpsertByIdSupport();
    }

    static class ExecutableUpsertByIdSupport implements ExecutableOperation {

        @Override
        public void one(Runnable sdkCalls) {
            sdkCalls.run();
        }
    }
}
