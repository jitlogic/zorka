package com.jitlogic.zorka.ext.sample;

/**
 * The two methods of {@code org.apache.catalina.connector.Request} the sample reads. {@code Dyn.as} presents the
 * application's request object as this interface, without the sample linking to Tomcat: the generated glue calls the
 * same-named methods of the object. The interface is {@code public} because the glue is defined in another class
 * loader and cannot implement a non-public one.
 */
public interface SampleRequest {

    String getMethod();

    String getRequestURI();
}
