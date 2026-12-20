package graphql;

import java.util.List;

/** Fake of GraphQL Java's execution result. */
public interface ExecutionResult {

    List<GraphQLError> getErrors();
}
