package graphql.language;

/** Fake of GraphQL Java's operation definition. */
public class OperationDefinition {

    public enum Operation {
        QUERY, MUTATION, SUBSCRIPTION
    }

    private final String name;
    private final Operation operation;

    public OperationDefinition(String name, Operation operation) {
        this.name = name;
        this.operation = operation;
    }

    public String getName() {
        return name;
    }

    public Operation getOperation() {
        return operation;
    }
}
