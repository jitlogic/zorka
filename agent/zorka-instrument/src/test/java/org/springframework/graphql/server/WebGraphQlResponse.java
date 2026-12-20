package org.springframework.graphql.server;

import graphql.ExecutionResult;
import org.springframework.graphql.support.DefaultExecutionGraphQlResponse;

/** Fake of Spring GraphQL's transport response: constructs its superclass again with the same input. */
public class WebGraphQlResponse extends DefaultExecutionGraphQlResponse {

    public WebGraphQlResponse(DefaultExecutionGraphQlResponse response) {
        super(response);
    }

    private WebGraphQlResponse(WebGraphQlResponse original, ExecutionResult result) {
        super(original.getExecutionInput(), result);
    }

    /** As {@code transform(Consumer<Builder>)}: a copy with the same input and result. */
    public WebGraphQlResponse transform() {
        return new WebGraphQlResponse(this, getExecutionResult());
    }
}
