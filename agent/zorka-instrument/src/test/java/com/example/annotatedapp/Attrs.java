package com.example.annotatedapp;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Target;

import java.util.List;

/** {@code @Attr} to {@code TRACE} and {@code SPAN}. Expressions name parameters by position only. */
public class Attrs implements AttrsInterface {

    private final String name;

    public Attrs(String name) {
        this.name = name;
    }

    public static void raw(@Attr("i") int i, @Attr("l") long l, @Attr("d") double d, @Attr("b") boolean b,
                           @Attr("s") String s, @Attr("c") char c, @Attr("o") Object o) {
    }

    public static String wide(long l, double d, @Attr(value = "third", expr = "${arg.id}/${arg3.status}") Order o, int i,
                              @Attr(value = "fifth", expr = "${arg}-${arg4}") String s) {
        return "x";
    }

    @Attr("result.raw")
    @Attr(value = "result.text", expr = "${result} of ${arg1}")
    @Attr(value = "failure", expr = "${error.message}")
    @Attr(value = "outcome", expr = "${result|error.message}")
    @Attr(value = "both", expr = "${result:none}/${error.message:none}")
    @Attr(value = "arg", expr = "${arg1}")
    @Attr(value = "constant", expr = "always")
    @Attr(value = "took", expr = "${time}")
    public static int divide(int a, int b) {
        return a / b;
    }

    @Attr(value = "took", expr = "${time}")
    public static void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    @Attr("list")
    public static List<String> list(Order o) {
        return o.items;
    }

    @Attr("nothing")
    public static String nothing() {
        return null;
    }

    public static void change(@Attr("order") @Attr(value = "before", expr = "${arg.status}") Order o) {
        o.status = "CHANGED";
    }

    @Attr(value = "at.end", expr = "${arg1.status} ${result}")
    public static String changeAtEnd(Order o) {
        o.status = "CHANGED";
        return "r";
    }

    public static String overload(@Attr("text") String s) {
        return s;
    }

    public static Object overloads() {
        return overload("a") + overload(7);
    }

    private static String overload(@Attr("number") int i) {
        return "" + i;
    }

    public static Object instance() {
        Attrs a = new Attrs("me");
        return a.hidden("x") + a.byDefault("y");
    }

    @Attr(value = "who", expr = "${self.name}")
    private String hidden(@Attr("p") String p) {
        return p;
    }

    @Attr(value = "level", expr = "${arg1}")
    public static int recursive(int level) {
        return level == 0 ? 0 : recursive(level - 1);
    }

    @Attr(value = "tee", expr = "${arg1} ${arg2}")
    public static void clash(String T1, String T, String CALL) {
    }

    @Attr(value = "constant", expr = "always the same")
    public static void constant() {
    }

    @Attr(value = "nowhere", expr = "x", to = {})
    public static void nowhere() {
    }

    // ---- SPAN

    public static void toSpan(@Attr(value = "last", to = Target.SPAN) String s) {
    }

    public static void toSpanTwice() {
        toSpan("one");
        toSpan("two");
    }

    @Attr(value = "sum", to = Target.SPAN)
    @Attr(value = "sum.failure", expr = "${error.message}", to = Target.SPAN)
    @Attr(value = "sum.text", expr = "${result}!", to = {Target.SPAN, Target.TRACE})
    public static int resultToSpan(int a, int b) {
        return a / b;
    }
}
