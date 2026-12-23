package com.couchbase.client.core.msg.query;

import com.couchbase.client.core.cnc.RequestTracer;
import com.couchbase.client.core.msg.BaseRequest;
import com.couchbase.client.core.msg.Response;

/** Fake query request: the parameters are only in its encoded body, which the fake leaves out. */
public class QueryRequest extends BaseRequest<Response> {

    private final String statement;
    private final String bucket;
    private final String scope;

    public QueryRequest(String statement, String bucket, String scope) {
        this.statement = statement;
        this.bucket = bucket;
        this.scope = scope;
    }

    @Override
    public String name() {
        return "query";
    }

    public String statement() {
        return statement;
    }

    @Override
    public String bucket() {
        return bucket;
    }

    public String scope() {
        return scope;
    }

    /** The execution of a prepared query: a new request. */
    public QueryRequest toExecuteRequest(String preparedName, String encodedPlan, RequestTracer tracer) {
        return new QueryRequest(statement, bucket, scope);
    }
}
