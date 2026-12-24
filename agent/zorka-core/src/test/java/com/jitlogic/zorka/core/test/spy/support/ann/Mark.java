package com.jitlogic.zorka.core.test.spy.support.ann;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Runtime retention. */
@Retention(RetentionPolicy.RUNTIME)
public @interface Mark {
    String value() default "default";
}
