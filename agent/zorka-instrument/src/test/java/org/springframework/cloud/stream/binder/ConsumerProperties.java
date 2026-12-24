package org.springframework.cloud.stream.binder;

/** Fake of the properties of a consumer binding. */
public class ConsumerProperties {

    private String bindingName;

    public String getBindingName() {
        return bindingName;
    }

    public void populateBindingName(String bindingName) {
        this.bindingName = bindingName;
    }
}
