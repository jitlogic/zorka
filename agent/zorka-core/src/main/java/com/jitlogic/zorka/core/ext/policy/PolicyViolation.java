package com.jitlogic.zorka.core.ext.policy;

/** One violation found by the {@link PolicyCheck}. Immutable. */
public final class PolicyViolation {

    /** What kind of violation it is. */
    public enum Kind {
        /** A call or reference that the policy forbids outright. */
        FORBIDDEN("forbidden"),
        /** A reference to a class outside the allowlist. */
        NOT_ALLOWED("not allowed"),
        /** A class that could not be parsed. */
        UNREADABLE("unreadable");

        private final String text;

        Kind(String text) {
            this.text = text;
        }

        String text() {
            return text;
        }
    }

    private final String className;
    private final String location;
    private final int line;
    private final Kind kind;
    private final String target;

    PolicyViolation(String className, String location, int line, Kind kind, String target) {
        this.className = className;
        this.location = location;
        this.line = line;
        this.kind = kind;
        this.target = target;
    }

    /** @return binary name of the class containing the reference (the entry path for UNREADABLE) */
    public String className() {
        return className;
    }

    /** @return {@code <header>}, {@code field <name>} or {@code method <name><descriptor>} */
    public String location() {
        return location;
    }

    /** @return first line in the location where the target occurs, -1 if unknown */
    public int line() {
        return line;
    }

    public Kind kind() {
        return kind;
    }

    /**
     * @return FORBIDDEN: {@code owner.member} or the class in binary form; NOT_ALLOWED: the referenced class;
     * UNREADABLE: the parser's message
     */
    public String target() {
        return target;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PolicyViolation)) {
            return false;
        }
        PolicyViolation v = (PolicyViolation) o;
        return line == v.line && kind == v.kind && className.equals(v.className)
            && location.equals(v.location) && target.equals(v.target);
    }

    @Override
    public int hashCode() {
        int h = className.hashCode();
        h = 31 * h + location.hashCode();
        h = 31 * h + line;
        h = 31 * h + kind.hashCode();
        h = 31 * h + target.hashCode();
        return h;
    }

    @Override
    public String toString() {
        return className + " " + location + (line > 0 ? " line " + line : "") + ": " + kind.text() + " " + target;
    }
}
