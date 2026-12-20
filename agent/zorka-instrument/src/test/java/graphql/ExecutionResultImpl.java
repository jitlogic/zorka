package graphql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Fake of GraphQL Java's result implementation. */
public class ExecutionResultImpl implements ExecutionResult {

    private final List<GraphQLError> errors;

    public ExecutionResultImpl(List<GraphQLError> errors) {
        this.errors = Collections.unmodifiableList(new ArrayList<GraphQLError>(errors));
    }

    @Override
    public List<GraphQLError> getErrors() {
        return errors;
    }
}
