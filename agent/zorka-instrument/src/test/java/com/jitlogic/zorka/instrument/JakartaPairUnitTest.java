/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.instrument.test.support.CatalogRuns;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Every {@code javax} dependency in the golden files has its {@code jakarta} twin ({@link JakartaPairChecker}), with
 * the Modules of the families that have not paired theirs yet on the exemption list; the checker itself runs on the
 * fixtures of {@code src/test/resources/jakarta-pair/}.
 */
public class JakartaPairUnitTest {

    /**
     * Module id to "family Epic: reason". A family removes its Module's entry when it registers that Module's
     * {@code jakarta} names (the test fails with "stale exemption" until it does).
     */
    static final Map<String, String> EXEMPTIONS = exemptions();

    private static Map<String, String> exemptions() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("http", "005-SPRING-MON/WEB: servlet Probes get their jakarta.servlet twins with the web server family");
        m.put("jms", "005-SPRING-MON/MESSAGING: JMS Probes get their jakarta.jms twins with the messaging family");
        return Collections.unmodifiableMap(m);
    }

    private static final List<String> DECISION_2 = Arrays.asList("ejb", "rest", "soap", "apache/cxf", "apache/axis2",
        "servers/glassfish", "servers/grizzly", "servers/jbossejb", "servers/wls");

    private static File fixtures() throws URISyntaxException {
        return new File(JakartaPairUnitTest.class.getResource("/jakarta-pair/paired.txt").toURI()).getParentFile();
    }

    @Test
    public void goldenFilesPairEveryJavaxDependencyExceptTheFamiliesExemptions() throws IOException {
        assertEquals(Collections.emptyList(), JakartaPairChecker.check(CatalogRuns.goldenRoot(), EXEMPTIONS));
    }

    @Test
    public void exemptionsNameTheirFamilyEpicAndNeverAModuleOfThisIssue() {
        for (Map.Entry<String, String> e : EXEMPTIONS.entrySet()) {
            assertTrue(e.getKey(), e.getValue().startsWith("005-SPRING-MON/"));
            assertTrue(e.getKey() + " is a decision-2 Module", !DECISION_2.contains(e.getKey()));
        }
    }

    @Test
    public void fixturesFailForTheUnpairedModuleAndTheStaleExemptionOnly() throws Exception {
        Map<String, String> ex = Collections.singletonMap("paired", "005-SPRING-MON/X: nothing to exempt");

        assertEquals(Arrays.asList(
            "paired: stale exemption",
            "unpaired: match 500: javax.ws.rs.Path/value  (**)V, [a=0x0000,f=0x0401]: no jakarta counterpart"),
            JakartaPairChecker.check(fixtures(), ex));
    }

    @Test
    public void exemptedModuleWithUnpairedLinesIsQuiet() throws Exception {
        assertEquals(Collections.emptyList(),
            JakartaPairChecker.check(fixtures(), Collections.singletonMap("unpaired", "005-SPRING-MON/X: later")));
    }

    @Test
    public void namespaceRewriteFollowsTheJakartaList() {
        assertEquals("jakarta.ws.rs.Path", JakartaPairChecker.toJakarta("javax.ws.rs.Path"));
        assertEquals("javax.annotation.processing.X", JakartaPairChecker.toJakarta("javax.annotation.processing.X"));
        assertEquals("javax.transaction.xa.X", JakartaPairChecker.toJakarta("javax.transaction.xa.X"));
        assertEquals("jakarta.transaction.Transactional", JakartaPairChecker.toJakarta("javax.transaction.Transactional"));
        assertEquals("javax.jmsx.Y", JakartaPairChecker.toJakarta("javax.jmsx.Y"));
        assertEquals("javax.naming.InitialContext", JakartaPairChecker.toJakarta("javax.naming.InitialContext"));
        assertEquals("(Ljakarta/servlet/ServletRequest;**)V",
            JakartaPairChecker.toJakarta("(Ljavax/servlet/ServletRequest;**)V"));
        assertEquals("jakarta.security.auth.message.X javax.security.auth.Subject",
            JakartaPairChecker.toJakarta("javax.security.auth.message.X javax.security.auth.Subject"));
        assertEquals("org.javax.servlet.X", JakartaPairChecker.toJakarta("org.javax.servlet.X"));
        assertEquals("trigger jakarta.servlet", JakartaPairChecker.toJakarta("trigger javax.servlet"));
    }
}
