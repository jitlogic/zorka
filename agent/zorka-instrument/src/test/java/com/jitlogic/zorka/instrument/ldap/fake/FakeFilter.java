package com.jitlogic.zorka.instrument.ldap.fake;

/** Duck-typed Spring LDAP {@code Filter}: {@code encode()} gives the RFC 4515 text. */
public class FakeFilter {

    private final String text;

    public FakeFilter(String text) {
        this.text = text;
    }

    public String encode() {
        return text;
    }

    @Override
    public String toString() {
        return text;
    }
}
