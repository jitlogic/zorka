package org.springframework.data.rest.core.mapping;

import org.springframework.data.repository.core.RepositoryMetadata;

/** Fake of the package-private description of a repository's resource; the repository is in a field only. */
public class RepositoryAwareResourceMetadata implements ResourceMetadata {

    private final Class<?> domainType;
    private final RepositoryMetadata repositoryMetadata;

    public RepositoryAwareResourceMetadata(Class<?> domainType, RepositoryMetadata repositoryMetadata) {
        this.domainType = domainType;
        this.repositoryMetadata = repositoryMetadata;
    }

    @Override
    public Class<?> getDomainType() {
        return domainType;
    }
}
