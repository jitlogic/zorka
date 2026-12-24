package com.jitlogic.zorka.core.test.spy.support;

import com.jitlogic.zorka.core.test.spy.support.ann.Full;
import com.jitlogic.zorka.core.test.spy.support.ann.Level;
import com.jitlogic.zorka.core.test.spy.support.ann.Mark;
import com.jitlogic.zorka.core.test.spy.support.ann.Part;

import java.util.function.Function;

/** Methods with annotations of package {@code ann}, and ones that must not reach a handler. */
@Mark("class")
public abstract class AnnotatedFixture implements Function<String, String> {

    /** The concrete class to create; it has no annotations. */
    public static class Impl extends AnnotatedFixture {
        @Override
        public void missing() {
        }
    }

    @Mark("constructor")
    public AnnotatedFixture() {
    }

    @Full(number = 7, big = 8L, real = 1.5, flag = true, letter = 'x', text = "abc", type = String.class,
            level = Level.HIGH, part = @Part("p"), numbers = {1, 2}, texts = {"a", "b"}, types = {int.class, Level.class},
            levels = {Level.HIGH, Level.LOW}, parts = {@Part("p1"), @Part("p2")})
    @Mark
    @Deprecated
    public void full() {
    }

    @Full(numbers = {}, texts = {})
    public void emptyArrays() {
    }

    public String params(long id, @Mark("d") double amount, @Part("n") @Mark("n2") String name) {
        String local = name + id;
        return local + amount;
    }

    public static String staticParams(double amount, @Mark("s") long id, @Part("t") String text) {
        return text + id + amount;
    }

    @Mark("one")
    public String overloaded(String a) {
        return "S" + a;
    }

    @Mark("two")
    public String overloaded(int a) {
        return "I" + a;
    }

    @Mark("throws")
    public void failing() {
        throw new IllegalStateException("failing");
    }

    /** Has a bridge method {@code apply(Object)}, which javac gives the annotation too. */
    @Override
    @Mark("bridged")
    public String apply(String s) {
        Function<String, String> lambda = x -> x + s;
        return lambda.apply("l");
    }

    @Mark("abstract")
    public abstract void missing();
}
