package com.example.annotatedapp;

import com.jitlogic.zorka.annotations.TracePoint;

/** {@code @TracePoint} on a method and on a class. */
public final class TracePoints {

    private TracePoints() {
    }

    @TracePoint
    public static String marked() {
        return unmarked();
    }

    public static String unmarked() {
        return "x";
    }

    public static Object wholeClass() {
        Whole w = new Whole();
        return w.visible() + Whole.shared() + w.inPackage();
    }

    @TracePoint
    public static class Whole extends Inherited {

        public String visible() {
            return "v" + hidden() + inherited();
        }

        public static String shared() {
            return "s";
        }

        String inPackage() {
            return "p";
        }

        private String hidden() {
            return "h";
        }
    }

    public static class Inherited {
        public String inherited() {
            return "i";
        }
    }
}
