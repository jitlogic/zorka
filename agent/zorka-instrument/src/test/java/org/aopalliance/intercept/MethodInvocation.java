package org.aopalliance.intercept;

import java.lang.reflect.Method;

/** Fake of the AOP Alliance interface, with its real name. */
public interface MethodInvocation {

    Method getMethod();

    Object[] getArguments();

    Object proceed() throws Throwable;
}
