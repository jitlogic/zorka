package org.glassfish.jersey.process;

/** Test stub under Jersey's name: gives {@code ResourceMethodInvoker} its bridge method {@code apply(Object)}. */
public interface Inflector<DATA, RESULT> {

    RESULT apply(DATA data);
}
