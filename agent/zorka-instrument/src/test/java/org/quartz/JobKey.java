package org.quartz;

/** Quartz fake. */
public final class JobKey {

    private final String name;
    private final String group;

    public JobKey(String name, String group) {
        this.name = name;
        this.group = group;
    }

    public String getName() {
        return name;
    }

    public String getGroup() {
        return group;
    }
}
