package com.jitlogic.zorka.instrument.ldap;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@link LdapFilters#sanitize}: every assertion value becomes {@code ?}; malformed filters give null. */
public class LdapFiltersUnitTest {

    private static void check(String filter, String expected, String... secrets) {
        String out = LdapFilters.sanitize(filter);
        assertEquals(filter, expected, out);
        for (String secret : secrets) {
            assertFalse(filter + " leaks " + secret, out.contains(secret));
        }
    }

    @Test
    public void equality() {
        check("(uid=jdoe)", "(uid=?)", "jdoe");
    }

    @Test
    public void approx() {
        check("(cn~=Johnny)", "(cn~=?)", "Johnny");
    }

    @Test
    public void greaterOrEqual() {
        check("(uidNumber>=1042)", "(uidNumber>=?)", "1042");
    }

    @Test
    public void lessOrEqual() {
        check("(pwdChangedTime<=20261220)", "(pwdChangedTime<=?)", "20261220");
    }

    @Test
    public void presenceStays() {
        check("(mail=*)", "(mail=*)");
    }

    @Test
    public void substrings() {
        check("(cn=Jo*n*)", "(cn=?)", "Jo");
        check("(cn=*secret*)", "(cn=?)", "secret");
        check("(cn=*x)", "(cn=?)", "x)");
    }

    @Test
    public void extensibleMatchWithDnAndRule() {
        check("(ou:dn:caseExactMatch:=Sales)", "(ou:dn:caseExactMatch:=?)", "Sales");
        check("(:dn:2.4.6.8.10:=Dino)", "(:dn:2.4.6.8.10:=?)", "Dino");
        check("(cn:1.2.3.4.5:=Fred Flintstone)", "(cn:1.2.3.4.5:=?)", "Fred");
        check("(sn:dn:=Smith)", "(sn:dn:=?)", "Smith");
    }

    @Test
    public void nesting() {
        check("(&(objectClass=person)(|(uid=jdoe)(cn=Jo*n*)))", "(&(objectClass=?)(|(uid=?)(cn=?)))",
            "person", "jdoe", "Jo");
        check("(!(userAccountControl:1.2.840.113556.1.4.803:=2))", "(!(userAccountControl:1.2.840.113556.1.4.803:=?))");
        check("(&(!(uid=root))(mail=*))", "(&(!(uid=?))(mail=*))", "root");
    }

    @Test
    public void escapes() {
        check("(cn=a\\2ab\\29c\\28)", "(cn=?)", "a", "b");
        check("(cn=\\2a)", "(cn=?)");
        check("(cn=x\\))", "(cn=?)", "x");
    }

    @Test
    public void jndiPlaceholders() {
        check("(uid={0})", "(uid=?)", "{0}");
        check("(&(uid={0})(ou={1}))", "(&(uid=?)(ou=?))", "{0}", "{1}");
    }

    @Test
    public void bareItem() {
        check("uid=jdoe", "uid=?", "jdoe");
        check("objectClass=*", "objectClass=*");
    }

    @Test
    public void optionsAndOids() {
        check("(cn;lang-de=Hans)", "(cn;lang-de=?)", "Hans");
        check("(2.5.4.3=Hans)", "(2.5.4.3=?)", "Hans");
    }

    @Test
    public void emptyValueIsMasked() {
        check("(cn=)", "(cn=?)");
    }

    @Test
    public void tenKilobyteFilter() {
        StringBuilder in = new StringBuilder("(|");
        StringBuilder expected = new StringBuilder("(|");
        while (in.length() < 10240) {
            in.append("(uid=user").append(in.length()).append("secret)");
            expected.append("(uid=?)");
        }
        in.append(')');
        expected.append(')');
        check(in.toString(), expected.toString(), "secret", "user");
    }

    @Test
    public void deepNestingDoesNotOverflow() {
        StringBuilder in = new StringBuilder();
        StringBuilder expected = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            in.append("(!");
            expected.append("(!");
        }
        in.append("(uid=x)");
        expected.append("(uid=?)");
        for (int i = 0; i < 5000; i++) {
            in.append(')');
            expected.append(')');
        }
        assertEquals(expected.toString(), LdapFilters.sanitize(in.toString()));
    }

    @Test
    public void malformedGivesNull() {
        String[] bad = {
            null, "", "   ", "(", ")", "(uid=x", "(uid=x))", "((uid=x)", "(&(uid=x)", "(uid=x)(cn=y)",
            "(uid)", "(=x)", "(u id=x)", "(uid=a(b)", "uid=x)", "(cn=x\\", "(&(uid=x)garbage)", "(cn::=x)",
            "(:dn:=x)", "(cn~x)", "x", "(cn:rule=x)"
        };
        for (String f : bad) {
            assertNull(f, LdapFilters.sanitize(f));
        }
    }

    @Test
    public void neverThrowsOnArbitraryInput() {
        String chars = "()&|!=~<>*:\\{}0ab ;.";
        java.util.Random rnd = new java.util.Random(42);
        for (int k = 0; k < 20000; k++) {
            StringBuilder sb = new StringBuilder();
            int len = rnd.nextInt(20);
            for (int j = 0; j < len; j++) {
                sb.append(chars.charAt(rnd.nextInt(chars.length())));
            }
            String out = LdapFilters.sanitize(sb.toString());
            assertTrue(out == null || !out.isEmpty());
        }
    }
}
