package graphql;

/** Fake of GraphQL Java's error. */
public interface GraphQLError {

    String getMessage();

    ErrorClassification getErrorType();
}
