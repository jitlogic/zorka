package com.jitlogic.zorka.instrument.libs.graphql;

/** Names shared by the GraphQL Module tests. */
final class GraphQlFixture {

    /** Packages of the fakes and of the fake application, loaded through the agent's transformer. */
    static final String[] PREFIXES = {"graphql.", "org.springframework.graphql.", "com.example.graphqlapp.",
        "com.example.http."};

    static final String APP = "com.example.graphqlapp.GraphQlScenarios";

    private GraphQlFixture() {
    }
}
