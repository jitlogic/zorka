package graphql;

/** Fake of GraphQL Java's own classifications. */
public enum ErrorType implements ErrorClassification {
    InvalidSyntax, ValidationError, DataFetchingException, ExecutionAborted
}
