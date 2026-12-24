package com.example.springdataapp;

import org.springframework.data.rest.webmvc.RootResourceInformation;
import org.springframework.data.rest.webmvc.config.RootResourceInformationHandlerMethodArgumentResolver;

/** The argument of a Data REST request over the fakes. */
public final class RestScenarios {

    private RestScenarios() {
    }

    /** @return true when the resolver returns the very object it resolved */
    public static Object resolves() throws Exception {
        RootResourceInformation resolved = new RootResourceInformation(() -> ItemRepository.class);
        return new RootResourceInformationHandlerMethodArgumentResolver(resolved)
            .resolveArgument(null, null, null, null) == resolved;
    }
}
