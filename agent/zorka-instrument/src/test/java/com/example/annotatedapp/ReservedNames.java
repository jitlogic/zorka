package com.example.annotatedapp;

import com.jitlogic.zorka.annotations.Attr;

/** Parameters named like something else of the reference. */
public final class ReservedNames {

    private ReservedNames() {
    }

    @Attr(value = "error", expr = "${error:none}/${result}")
    @Attr(value = "self", expr = "${self}")
    public static String reservedToo(String error, String self) {
        return "returned";
    }
}
