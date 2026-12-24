package com.example.annotatedapp;

import com.example.annotatedtypes.Order;
import com.jitlogic.zorka.annotations.Attr;

/** Expressions that name parameters: they need the names in the class file. */
public final class Names {

    private Names() {
    }

    @Attr(value = "named", expr = "${order.id} ${count}")
    @Attr(value = "positions", expr = "${arg2.id} ${arg1}")
    public static void byName(long count, Order order) {
    }

    /** The names of the reference win over parameters. */
    @Attr(value = "first", expr = "${arg1}")
    @Attr(value = "result", expr = "${result}")
    public static String reserved(String arg2, String arg1, String result) {
        return "returned";
    }
}
