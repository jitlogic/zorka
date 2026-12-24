package com.example.annotatedapp;

import com.jitlogic.zorka.annotations.Attr;

public interface AttrsInterface {

    default String byDefault(@Attr("q") String q) {
        return q;
    }
}
