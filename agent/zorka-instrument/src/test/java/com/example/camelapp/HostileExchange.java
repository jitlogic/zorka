package com.example.camelapp;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.apache.camel.CamelContext;
import org.apache.camel.Message;
import org.apache.camel.support.DefaultExchange;

/** An exchange whose getters throw to everyone but Camel and the application, so only to the agent. */
public class HostileExchange extends DefaultExchange {

    public HostileExchange(CamelContext context) {
        super(context);
    }

    private static void check(String where) {
        String caller = new Throwable().getStackTrace()[2].getClassName();
        if (!caller.startsWith("org.apache.camel.") && !caller.startsWith("com.example.camelapp.")) {
            throw new InjectedFault(where);
        }
    }

    @Override
    public Message getIn() {
        check("getIn");
        return super.getIn();
    }

    @Override
    public Exception getException() {
        check("getException");
        return super.getException();
    }

    @Override
    public CamelContext getContext() {
        check("getContext");
        return super.getContext();
    }
}
