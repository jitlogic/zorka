package com.datastax.oss.driver.api.core.cql;

import com.datastax.oss.driver.api.core.ConsistencyLevel;
import com.datastax.oss.driver.api.core.session.Request;

/** Test stub named as the Cassandra java-driver's statement. */
public interface Statement<SelfT extends Statement<SelfT>> extends Request {
    ConsistencyLevel getConsistencyLevel();
}
