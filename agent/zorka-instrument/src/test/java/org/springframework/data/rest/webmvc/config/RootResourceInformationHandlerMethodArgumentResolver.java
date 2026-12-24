package org.springframework.data.rest.webmvc.config;

import org.springframework.data.rest.webmvc.RootResourceInformation;

/** Fake of the resolver; the narrower return type gives it a bridge method, as the real one has. */
public class RootResourceInformationHandlerMethodArgumentResolver implements ArgumentResolver {

    private final RootResourceInformation resolved;

    public RootResourceInformationHandlerMethodArgumentResolver(RootResourceInformation resolved) {
        this.resolved = resolved;
    }

    @Override
    public RootResourceInformation resolveArgument(Object parameter, Object mavContainer, Object webRequest,
                                                   Object binderFactory) throws Exception {
        return resolved;
    }
}
