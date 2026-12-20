package com.example.graphqlapp;

import com.example.http.OuterClient;
import com.example.http.Wire;
import graphql.ErrorClassification;
import graphql.ErrorType;
import graphql.ExecutionInput;
import graphql.GraphQL;
import graphql.GraphQLError;
import org.springframework.graphql.execution.DefaultExecutionGraphQlService;
import org.springframework.graphql.server.WebGraphQlResponse;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GraphQL executions through the fakes, as Spring GraphQL's service makes them; the test reaches them through
 * {@code TransformingLoader.call} with JDK types only. The response is built on another thread.
 *
 * <p>Flags: {@code parent} (run inside an outer HTTP client Span of {@code test/http-ext}), {@code nested} (a data
 * fetcher runs a second execution through {@code GraphQL.execute}), {@code abort} (the future fails with a
 * {@code GraphQLError} exception, which becomes a response), {@code fail} (the future fails with another exception:
 * no response), {@code throw} ({@code executeAsync} throws synchronously: {@code sameThrown} tells whether the caller got that
 * very exception), {@code hostileOperation}, {@code hostileResult}, {@code hostileError}.</p>
 */
public final class GraphQlScenarios {

    private GraphQlScenarios() {
    }

    /** Runs a step on a thread of its own and waits for it. */
    static final DefaultExecutionGraphQlService.Completer OTHER_THREAD = step -> {
        final Throwable[] failure = new Throwable[1];
        Thread t = new Thread(() -> {
            try {
                step.run();
            } catch (Throwable e) {
                failure[0] = e;
            }
        }, "graphql-completer");
        t.start();
        try {
            t.join(10000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (failure[0] instanceof RuntimeException) {
            throw (RuntimeException) failure[0];
        }
        if (failure[0] != null) {
            throw new IllegalStateException(failure[0]);
        }
    };

    /** A {@code GraphQLError} thrown out of the execution, as an aborted execution. */
    public static final class AbortError extends RuntimeException implements GraphQLError {
        public AbortError() {
            super("aborted");
        }

        @Override
        public ErrorClassification getErrorType() {
            return ErrorType.ExecutionAborted;
        }
    }

    static ErrorClassification classification(String name) {
        for (ErrorType t : ErrorType.values()) {
            if (t.name().equals(name)) {
                return t;
            }
        }
        return name != null ? org.springframework.graphql.execution.ErrorType.valueOf(name) : null;
    }

    /**
     * One execution.
     *
     * @param operation {@code query}, {@code mutation}; null for a document that does not validate
     * @param name      operation name, null for anonymous
     * @param errors    classification names of the result's errors (GraphQL Java's or Spring's)
     * @param flags     comma-separated flags, see the class
     * @return {@code response} (built or not), {@code errors} (of the response), {@code privateReads}
     */
    public static Map<String, Object> execute(String operation, String name, List<String> errors, String flags) {
        final List<String> f = Arrays.asList(flags != null ? flags.split(",") : new String[0]);
        final ExecutionInput.Script s = new ExecutionInput.Script();
        s.operation = operation;
        s.name = name;
        for (String e : errors) {
            s.errors.add(new GraphQL.SimpleError("error " + e, classification(e)));
        }
        if (f.contains("hostileError")) {
            s.errors.add(0, new GraphQL.HostileError());
        }
        s.hostileOperation = f.contains("hostileOperation");
        s.hostileResult = f.contains("hostileResult");
        if (f.contains("abort")) {
            s.failure = new AbortError();
        } else if (f.contains("fail")) {
            s.failure = new IllegalStateException("engine failure");
        }
        if (f.contains("throw")) {
            s.syncFailure = new IllegalStateException("sync failure");
        }
        final GraphQL graphQl = new GraphQL();
        if (f.contains("nested")) {
            s.fetcher = () -> {
                ExecutionInput.Script inner = new ExecutionInput.Script();
                inner.operation = "mutation";
                inner.name = "Inner";
                graphQl.execute(ExecutionInput.of(inner));
            };
        }
        final WebGraphQlResponse[] response = new WebGraphQlResponse[1];
        final ExecutionInput input = ExecutionInput.of(s);
        if (s.syncFailure != null) {
            Map<String, Object> thrown = new LinkedHashMap<String, Object>();
            try {
                DefaultExecutionGraphQlService.execute(graphQl, input, OTHER_THREAD);
                thrown.put("sameThrown", Boolean.FALSE);
            } catch (RuntimeException e) {
                thrown.put("sameThrown", e == s.syncFailure);
            }
            return thrown;
        }
        if (f.contains("parent")) {
            new OuterClient(new Wire() {
                @Override
                public int send(Map<String, String> headers, String url) {
                    response[0] = DefaultExecutionGraphQlService.execute(graphQl, input, OTHER_THREAD);
                    return 200;
                }
            }).execute(new HashMap<String, String>(), "http://localhost/graphql", 1);
        } else {
            response[0] = DefaultExecutionGraphQlService.execute(graphQl, input, OTHER_THREAD);
        }
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        ret.put("response", response[0] != null);
        ret.put("sameInput", response[0] != null && response[0].getExecutionInput() == input);
        ret.put("errors", response[0] != null && !s.hostileResult
            ? response[0].getExecutionResult().getErrors().size() : -1);
        ret.put("privateReads", ExecutionInput.PRIVATE_READS.get());
        return ret;
    }
}
