package org.springframework.integration.context;

import java.util.function.Supplier;

/** Fake of the base of Spring Integration's components: a name and a type, read on each call. */
public abstract class IntegrationObjectSupport {

    private final Supplier<String> name;
    private final Supplier<String> type;

    protected IntegrationObjectSupport(Supplier<String> name, Supplier<String> type) {
        this.name = name;
        this.type = type;
    }

    public String getComponentName() {
        return name.get();
    }

    public String getComponentType() {
        return type.get();
    }
}
