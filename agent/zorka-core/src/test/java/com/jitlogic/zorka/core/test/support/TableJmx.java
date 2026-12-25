package com.jitlogic.zorka.core.test.support;

import javax.management.JMException;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.management.openmbean.*;
import java.util.Arrays;

/**
 * An MBean with a {@link TabularDataSupport} of one row: index columns k0, k1, ... holding the key parts (strings or
 * integers) and one more column.
 */
public class TableJmx implements TableJmxMBean {

    private final CompositeData row;
    private final TabularData table;

    public TableJmx(String column, String value, Object... key) throws OpenDataException {
        String[] index = new String[key.length];
        String[] names = new String[key.length + 1];
        OpenType<?>[] types = new OpenType<?>[names.length];
        for (int i = 0; i < key.length; i++) {
            index[i] = names[i] = "k" + i;
            types[i] = key[i] instanceof Integer ? SimpleType.INTEGER : SimpleType.STRING;
        }
        names[key.length] = column;
        types[key.length] = SimpleType.STRING;
        Object[] values = Arrays.copyOf(key, names.length, Object[].class);
        values[key.length] = value;

        CompositeType rowType = new CompositeType("row", "row", names, names, types);
        row = new CompositeDataSupport(rowType, names, values);
        TabularDataSupport data = new TabularDataSupport(new TabularType("table", "table", rowType, index));
        data.put(row);
        table = data;
    }

    /**
     * Registers {@code test:type=Table,name=<name>} beans. Only "one" answers the path Table.a.v: "twoParts" and
     * "intIndex" do not take the key "a", and "noColumn" has the column "w" instead of "v".
     */
    public static void registerTables(MBeanServer mbs) throws JMException {
        mbs.registerMBean(new TableJmx("v", "va", "a"), new ObjectName("test:type=Table,name=one"));
        mbs.registerMBean(new TableJmx("v", "vab", "a", "b"), new ObjectName("test:type=Table,name=twoParts"));
        mbs.registerMBean(new TableJmx("w", "wa", "a"), new ObjectName("test:type=Table,name=noColumn"));
        mbs.registerMBean(new TableJmx("v", "v7", 7), new ObjectName("test:type=Table,name=intIndex"));
    }

    @Override
    public TabularData getTable() {
        return table;
    }

    @Override
    public CompositeData getRow() {
        return row;
    }
}
