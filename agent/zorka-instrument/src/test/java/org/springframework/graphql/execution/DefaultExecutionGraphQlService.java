package org.springframework.graphql.execution;

import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import graphql.GraphQL;
import graphql.GraphQLError;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.graphql.support.DefaultExecutionGraphQlResponse;

import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Fake of Spring GraphQL's service: calls {@code executeAsync} with its input and builds the response from that very
 * input and the result on the thread that completes it; a future failing with a {@link GraphQLError} becomes a
 * response with that error (1.3+'s {@code onErrorResume}), any other failure gives no response.
 */
public final class DefaultExecutionGraphQlService {

    /** Runs a step on a thread of its own and waits for it. */
    public interface Completer {
        void complete(Runnable step);
    }

    private DefaultExecutionGraphQlService() {
    }

    /** @return the transport response, null when the execution failed without one */
    public static WebGraphQlResponse execute(GraphQL graphQl, final ExecutionInput input, Completer completer) {
        final CompletableFuture<ExecutionResult> future = graphQl.executeAsync(input);
        final WebGraphQlResponse[] ret = new WebGraphQlResponse[1];
        completer.complete(() -> {
            ExecutionResult result;
            try {
                result = future.join();
            } catch (CompletionException e) {
                if (!(e.getCause() instanceof GraphQLError)) {
                    return;
                }
                result = new ExecutionResultImpl(Collections.singletonList((GraphQLError) e.getCause()));
            }
            ret[0] = new WebGraphQlResponse(new DefaultExecutionGraphQlResponse(input, result)).transform();
        });
        return ret[0];
    }
}
