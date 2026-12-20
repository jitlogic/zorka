package graphql;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fake of GraphQL Java's execution input. The document is a {@link Script} of what the fake engine does: the
 * selected operation (none: validation fails), the errors of the result, a fetcher run inside the operation and an
 * exception the future fails with. {@link #getQuery()} and {@link #getVariables()} throw and are counted: the agent
 * must never read them.
 */
public class ExecutionInput {

    /** Calls of {@link #getQuery()} and {@link #getVariables()}. */
    public static final AtomicInteger PRIVATE_READS = new AtomicInteger();

    /** What the fake engine does for this input. */
    public static final class Script {
        /** {@code query}, {@code mutation}, {@code subscription}; null: the document does not validate. */
        public String operation;
        /** Operation name; null for an anonymous operation. */
        public String name;
        /** Errors of the result. */
        public final List<GraphQLError> errors = new ArrayList<GraphQLError>();
        /** Runs inside {@code executeOperation}, as a data fetcher. */
        public Runnable fetcher;
        /** The future fails with it instead of completing. */
        public Throwable failure;
        /** {@code executeAsync} throws it before returning a future. */
        public RuntimeException syncFailure;
        /** The operation definition's getters throw. */
        public boolean hostileOperation;
        /** The result's {@code getErrors()} throws. */
        public boolean hostileResult;
    }

    final Script script;

    private ExecutionInput(Script script) {
        this.script = script;
    }

    public static ExecutionInput of(Script script) {
        return new ExecutionInput(script);
    }

    public Script script() {
        return script;
    }

    /** A copy, as {@code ensureInputHasId} and {@code transform} make. */
    public ExecutionInput transform() {
        return new ExecutionInput(script);
    }

    public String getQuery() {
        PRIVATE_READS.incrementAndGet();
        throw new IllegalStateException("the document must not be read");
    }

    public Map<String, Object> getVariables() {
        PRIVATE_READS.incrementAndGet();
        throw new IllegalStateException("the variables must not be read");
    }
}
