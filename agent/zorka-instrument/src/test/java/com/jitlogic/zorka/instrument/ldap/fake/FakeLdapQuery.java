package com.jitlogic.zorka.instrument.ldap.fake;

import javax.naming.Name;

/** Duck-typed Spring LDAP {@code LdapQuery}: {@code base()} and {@code filter()}. */
public class FakeLdapQuery {

    private final Name base;
    private final FakeFilter filter;

    public FakeLdapQuery(Name base, String filter) {
        this.base = base;
        this.filter = new FakeFilter(filter);
    }

    public Name base() {
        return base;
    }

    public FakeFilter filter() {
        return filter;
    }
}
