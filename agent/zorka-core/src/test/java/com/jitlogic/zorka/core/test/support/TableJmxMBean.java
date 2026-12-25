package com.jitlogic.zorka.core.test.support;

import javax.management.openmbean.CompositeData;
import javax.management.openmbean.TabularData;

public interface TableJmxMBean {

    /** A JDK table with one row. */
    TabularData getTable();

    /** That row. */
    CompositeData getRow();
}
