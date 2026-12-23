package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.core.UtilLib;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;

/** Run by {@link AsciiJvmPasswordUnitTest} in a JVM whose default charset is US-ASCII. */
public class AsciiJvmPasswordChecks {

    private static final String PASSWORD = "zażółć😀";

    /** {@link #PASSWORD} encrypted from its UTF-8 bytes with the built-in key. */
    private static final String ENCRYPTED = "ENC:b05af6259180d6487063de8d8360273aae79c16abe3c5aefa46a332bec969964";

    private final UtilLib util = new UtilLib();

    @Before
    public void checkPlatformCharset() {
        assertEquals(StandardCharsets.US_ASCII, Charset.defaultCharset());
    }

    @Test
    public void testPwddecReadsThePasswordAsUtf8() {
        assertEquals(PASSWORD, util.pwddec(ENCRYPTED));
    }

    @Test
    public void testPwdencEncryptsTheUtf8BytesOfThePassword() {
        assertEquals(ENCRYPTED, util.pwdenc(PASSWORD));
    }
}
