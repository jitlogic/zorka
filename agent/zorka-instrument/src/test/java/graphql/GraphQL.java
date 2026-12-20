package graphql;

import graphql.execution.Execution;
import graphql.execution.ExecutionContext;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Fake of GraphQL Java's entry point: {@link #executeAsync} replaces its input (as {@code ensureInputHasId} does),
 * validates and runs the selected operation on the calling thread, and returns a completed future.
 */
public class GraphQL {

    public ExecutionResult execute(ExecutionInput input) {
        return executeAsync(input).join();
    }

    public CompletableFuture<ExecutionResult> executeAsync(ExecutionInput input) {
        ExecutionInput replaced = input.transform();
        ExecutionInput.Script s = replaced.script;
        if (s.syncFailure != null) {
            throw s.syncFailure;
        }
        CompletableFuture<ExecutionResult> f = new CompletableFuture<ExecutionResult>();
        if (s.failure != null) {
            f.completeExceptionally(s.failure);
            return f;
        }
        List<GraphQLError> errors = new ArrayList<GraphQLError>(s.errors);
        if (s.operation != null) {
            new Execution().execute(new ExecutionContext(replaced), new Object());
        } else if (errors.isEmpty()) {
            errors.add(new SimpleError("Validation error", ErrorType.ValidationError));
        }
        f.complete(s.hostileResult ? new HostileResult() : new ExecutionResultImpl(errors));
        return f;
    }

    /** A result whose errors cannot be read. */
    public static final class HostileResult implements ExecutionResult {
        @Override
        public List<GraphQLError> getErrors() {
            throw new IllegalStateException("hostile getErrors");
        }
    }

    /** An error whose classification and text cannot be read. */
    public static final class HostileError implements GraphQLError {
        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile getMessage");
        }

        @Override
        public ErrorClassification getErrorType() {
            throw new IllegalStateException("hostile getErrorType");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("hostile toString");
        }
    }

    /** An error with a message and a classification. */
    public static final class SimpleError implements GraphQLError {
        private final String message;
        private final ErrorClassification type;

        public SimpleError(String message, ErrorClassification type) {
            this.message = message;
            this.type = type;
        }

        @Override
        public String getMessage() {
            return message;
        }

        @Override
        public ErrorClassification getErrorType() {
            return type;
        }
    }
}
