package org.springframework.data.rest.webmvc;

import org.springframework.data.rest.core.mapping.ResourceMetadata;

/** Fake of what Data REST resolves for a request to a repository's resource. */
public class RootResourceInformation {

    private final ResourceMetadata resourceMetadata;

    public RootResourceInformation(ResourceMetadata resourceMetadata) {
        this.resourceMetadata = resourceMetadata;
    }

    public Class<?> getDomainType() {
        return resourceMetadata.getDomainType();
    }

    public ResourceMetadata getResourceMetadata() {
        return resourceMetadata;
    }
}
