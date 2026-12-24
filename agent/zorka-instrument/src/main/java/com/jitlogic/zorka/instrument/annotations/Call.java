package com.jitlogic.zorka.instrument.annotations;

/** State of one call of an annotated method, kept in its record from entry to exit. Used by one thread. */
final class Call {

    /** Field of the record; a key with a dot can't be the name of a parameter. */
    static final String FIELD = ".CALL";

    private static final Object[] NO_VALUES = new Object[0];

    /** The probe that made it. */
    final MethodProbe probe;

    /** What was read, by {@link Value#slot}; null: not read. */
    final Object[] values;

    /** {@code System.nanoTime()} just before the method body. */
    long start;

    /** The thread is in a Span: there is a Call Tree for the attributes. */
    boolean inTrace;

    /** {@code @Trace} applies to the call: the method has a Span, its own ({@link #began}) or another Module's. */
    boolean ownSpan;
    boolean began;

    /** The method has ended, with an exception when {@link #threw}. */
    boolean ended;
    boolean threw;

    Call(MethodProbe probe, int slots) {
        this.probe = probe;
        this.values = slots > 0 ? new Object[slots] : NO_VALUES;
    }
}
