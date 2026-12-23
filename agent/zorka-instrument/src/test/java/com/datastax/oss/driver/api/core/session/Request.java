package com.datastax.oss.driver.api.core.session;

import com.datastax.oss.driver.api.core.CqlIdentifier;

/** Test stub named as the Cassandra java-driver's request. */
public interface Request {
    CqlIdentifier getKeyspace();
}
