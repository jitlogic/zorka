package com.jitlogic.zorka.core.test.spy.support.ann;

/** Class retention (the default), with a member of every kind. */
public @interface Full {
    int number() default 0;
    long big() default 0;
    double real() default 0;
    boolean flag() default false;
    char letter() default 'a';
    String text() default "";
    Class<?> type() default Object.class;
    Level level() default Level.LOW;
    Part part() default @Part("");
    int[] numbers() default {};
    String[] texts() default {};
    Class<?>[] types() default {};
    Level[] levels() default {};
    Part[] parts() default {};
}
