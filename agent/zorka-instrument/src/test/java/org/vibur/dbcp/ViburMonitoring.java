package org.vibur.dbcp;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake of Vibur's MBean of one data source: a private constructor, run by the static {@code registerMBean}, which
 * holds the object as an MBean server does.
 */
public final class ViburMonitoring {

    private static final List<ViburMonitoring> REGISTERED = new ArrayList<ViburMonitoring>();

    private final ViburDBCPDataSource dataSource;
    public volatile int taken;
    public volatile int remainingCreated;

    private ViburMonitoring(ViburDBCPDataSource dataSource) {
        this.dataSource = dataSource;
    }

    public static synchronized void registerMBean(ViburDBCPDataSource dataSource) {
        REGISTERED.add(new ViburMonitoring(dataSource));
    }

    /** Only of the fake: the monitoring object of a data source, or null. */
    public static synchronized ViburMonitoring of(ViburDBCPDataSource dataSource) {
        for (ViburMonitoring m : REGISTERED) {
            if (m.dataSource == dataSource) {
                return m;
            }
        }
        return null;
    }

    public int getPoolTaken() {
        return taken;
    }

    public int getPoolRemainingCreated() {
        return remainingCreated;
    }

    public int getPoolMaxSize() {
        return dataSource.getPoolMaxSize();
    }
}
