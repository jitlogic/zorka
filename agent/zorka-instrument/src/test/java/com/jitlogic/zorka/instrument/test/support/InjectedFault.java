package com.jitlogic.zorka.instrument.test.support;

/** What every hostile value of {@link FaultValues} throws. Its stack trace shows the processor to fix. */
public class InjectedFault extends RuntimeException {

    public InjectedFault(String where) {
        super("injected fault: " + where);
    }
}
