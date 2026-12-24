package org.neo4j.driver;

import java.util.Map;

/** Test stub of the driver's {@code Query}: equal by text and parameters. */
public class Query {

    private final String text;
    private final Value parameters;

    public Query(String text, Value parameters) {
        this.text = text;
        this.parameters = parameters;
    }

    public String text() {
        return text;
    }

    public Value parameters() {
        return parameters;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Query && ((Query) o).text.equals(text) && ((Query) o).parameters == parameters;
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        throw new AssertionError("Query.toString() prints the parameter values: " + parameters.asObject());
    }
}
