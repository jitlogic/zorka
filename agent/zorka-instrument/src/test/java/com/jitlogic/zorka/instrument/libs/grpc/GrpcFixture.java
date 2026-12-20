package com.jitlogic.zorka.instrument.libs.grpc;

/** Names shared by the gRPC Module tests. */
final class GrpcFixture {

    /** Packages of the fakes and of the fake application, loaded through the agent's transformer. */
    static final String[] PREFIXES = {"io.grpc.", "com.example.grpcapp."};

    static final String APP = "com.example.grpcapp.GrpcScenarios";

    private GrpcFixture() {
    }
}
