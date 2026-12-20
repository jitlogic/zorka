package org.springframework.graphql.support;

import graphql.ExecutionInput;
import graphql.ExecutionResult;

/** Fake of Spring GraphQL's response: the re-wrapping constructor delegates to the main one, as the real one does. */
public class DefaultExecutionGraphQlResponse {

    private final ExecutionInput input;
    private final ExecutionResult result;

    public DefaultExecutionGraphQlResponse(ExecutionInput input, ExecutionResult result) {
        if (input == null || result == null) {
            throw new IllegalArgumentException("ExecutionInput and ExecutionResult are required");
        }
        this.input = input;
        this.result = result;
    }

    protected DefaultExecutionGraphQlResponse(DefaultExecutionGraphQlResponse response) {
        this(response.getExecutionInput(), response.getExecutionResult());
    }

    public ExecutionInput getExecutionInput() {
        return input;
    }

    public ExecutionResult getExecutionResult() {
        return result;
    }
}
