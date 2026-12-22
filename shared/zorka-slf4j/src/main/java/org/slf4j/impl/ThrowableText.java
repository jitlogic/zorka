package org.slf4j.impl;

/**
 * The text of an application exception, whose {@code toString} may throw. It repeats {@code ThrowableUtil.text} of
 * zorka-common: that module depends on this one, so it cannot be used here.
 */
final class ThrowableText {

    private ThrowableText() {
    }

    /**
     * @return {@code t.toString()}, the class name of {@code t} when that throws or gives {@code null};
     * {@code "null"} for no exception
     */
    static String text(Throwable t) {
        if (t == null) {
            return "null";
        }
        try {
            String ret = t.toString();
            if (ret != null) {
                return ret;
            }
        } catch (Throwable e) {
            // the class name has to do
        }
        return t.getClass().getName();
    }
}
