package org.hibernate.engine.spi;

import java.util.Map;

/** Test fake of a session factory: its name and its properties. */
public class SessionFactoryImplementor {

    private final String name;
    private final Map<String, Object> properties;

    public SessionFactoryImplementor(String name, Map<String, Object> properties) {
        this.name = name;
        this.properties = properties;
    }

    public String getName() {
        return name;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }
}
