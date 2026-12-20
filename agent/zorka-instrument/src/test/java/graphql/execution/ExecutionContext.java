package graphql.execution;

import graphql.ExecutionInput;

/** Fake of GraphQL Java's execution context: holds the replaced input. */
public class ExecutionContext {

    private final ExecutionInput input;

    public ExecutionContext(ExecutionInput input) {
        this.input = input;
    }

    public ExecutionInput getExecutionInput() {
        return input;
    }
}
