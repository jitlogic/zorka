package com.jitlogic.zorka.instrument.libs.fake;

/** Stands in for a {@code HystrixCommand}: {@code getCommandGroup()} and {@code getCommandKey()}. */
public class FakeHystrixCommand {

    public String getCommandGroup() {
        return "orders";
    }

    public String getCommandKey() {
        return "loadOrder";
    }
}
