package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.core.test.support.AsciiJvm;
import org.junit.Test;

/**
 * An {@code ENC:} password is encrypted by the command line tool in one JVM and decrypted by the agent in another, so
 * it must not depend on the platform charset of either.
 */
public class AsciiJvmPasswordUnitTest {

    @Test
    public void testEncryptedPasswordsAreUtf8WhenThePlatformCharsetIsAscii() throws Exception {
        AsciiJvm.run(AsciiJvmPasswordChecks.class);
    }
}
