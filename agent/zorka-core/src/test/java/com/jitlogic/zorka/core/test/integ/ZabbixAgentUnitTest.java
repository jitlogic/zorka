/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * 
 * ZORKA is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * 
 * ZORKA is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * 
 * You should have received a copy of the GNU General Public License along with
 * ZORKA. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.integ;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyException;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.ZabbixKeyTestObjects;
import com.jitlogic.zorka.core.test.integ.support.ZabbixWire;
import org.junit.Test;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixRequestHandler;

import static com.jitlogic.zorka.core.test.integ.support.ZabbixWire.frame;
import static org.junit.Assert.*;

public class ZabbixAgentUnitTest {


	private static InputStream mkIS(Object...args) {
		byte buf[] = new byte[2048];
		int pos = 0;
		for (Object arg : args) {
			if (arg instanceof String)
				for (char ch : ((String)arg).toCharArray())
					buf[pos++] = ((byte)ch);
			else if (arg instanceof Integer)
				buf[pos++] = ((byte)(int)(Integer)arg);
			else if (arg instanceof Byte)
				buf[pos++] = ((Byte)arg);
		}
		
		return new ByteArrayInputStream(buf, 0, pos);
	}
	
	
	@Test
	public void testParseBinaryRequests() throws Exception {
		assertEquals("abc", ZabbixRequestHandler.decode(mkIS("abc")));

		// This should be parsable by in both old LF-termiating and standard mode.
		InputStream is = mkIS("ZBXD", 1, 0x0b, 0,0,0,0,0,0,0, "system.load", 0x0a);
		assertEquals("system.load", ZabbixRequestHandler.decode(is));

		// Check if header and length field is really honoured
		InputStream is1 = mkIS("ZBXD", 1, 0x0b, 0,0,0,0,0,0,0, "system.loadxxx");
		assertEquals("system.load", ZabbixRequestHandler.decode(is1));
	}

	@Test
	public void testDecodeFramedRequestWithNegativeLengthIsNull() throws Exception {
		byte[] request = frame("abc");
		request[12] = (byte) 0x80; // top bit of the 8-byte length set
		assertNull(ZabbixRequestHandler.decode(new ByteArrayInputStream(request)));

		byte[] allOnes = frame("abc");
		Arrays.fill(allOnes, 5, 13, (byte) 0xff);
		assertNull(ZabbixRequestHandler.decode(new ByteArrayInputStream(allOnes)));
	}

	@Test
	public void testDecodeFramedRequestWithCutLengthFieldIsNull() throws Exception {
		byte[] request = frame("abc");
		for (int n = 0; n <= 7; n++) {
			byte[] cut = Arrays.copyOf(request, 5 + n);
			assertNull("length field cut after " + n + " bytes", ZabbixRequestHandler.decode(new ByteArrayInputStream(cut)));
		}
	}


	@Test
	public void testDecodeRequestWithNonAsciiKey() throws Exception {
		InputStream is = new ByteArrayInputStream(frame("t.str[czujnik-zażółć😀]"));
		assertEquals("t.str[czujnik-zażółć😀]", ZabbixRequestHandler.decode(is));
	}

	@Test
	public void testDecodePlainTextRequestWithNonAsciiKey() throws Exception {
		InputStream is = new ByteArrayInputStream("t.str[czujnik-zażółć😀]\n".getBytes(StandardCharsets.UTF_8));
		assertEquals("t.str[czujnik-zażółć😀]\n", ZabbixRequestHandler.decode(is));
	}

	private static String plainText(int length) {
		char[] chars = new char[length];
		Arrays.fill(chars, 'a');
		return new String(chars);
	}

	@Test
	public void testPlainTextRequestOverLimitIsRejectedNotCut() throws Exception {
		assertNull(ZabbixRequestHandler.decode(new ByteArrayInputStream((plainText(1025) + "\n").getBytes(StandardCharsets.UTF_8))));
		assertNull(ZabbixRequestHandler.decode(new ByteArrayInputStream(plainText(1025).getBytes(StandardCharsets.UTF_8))));
	}

	@Test
	public void testLongPlainTextRequestIsRejectedNotCut() throws Exception {
		String req = "system.run[" + plainText(2000 - 12) + "]"; // 2000 bytes, not counting the newline
		assertNull(ZabbixRequestHandler.decode(new ByteArrayInputStream((req + "\n").getBytes(StandardCharsets.UTF_8))));
		assertNull(ZabbixRequestHandler.decode(new ByteArrayInputStream(req.getBytes(StandardCharsets.UTF_8))));
	}

	@Test
	public void testPlainTextRequestAtLimitIsDecodedInFull() throws Exception {
		String req = plainText(1024);
		assertEquals(req + "\n", ZabbixRequestHandler.decode(new ByteArrayInputStream((req + "\n").getBytes(StandardCharsets.UTF_8))));
		assertEquals(req, ZabbixRequestHandler.decode(new ByteArrayInputStream(req.getBytes(StandardCharsets.UTF_8))));
	}


	// The reply tests call the handler directly: an echoed argument would pass even with both conversions broken.

	@Test
	public void testResultWithNonAsciiValueIsWrittenAsUtf8() throws Exception {
		ZabbixWire.FakeSocket socket = new ZabbixWire.FakeSocket(mkIS());

		new ZabbixRequestHandler(socket).handleResult("zażółć😀");

		assertArrayEquals(frame("zażółć😀"), socket.out.toByteArray());
	}

	@Test
	public void testErrorWithNonAsciiMessageIsWrittenAsUtf8() throws Exception {
		ZabbixWire.FakeSocket socket = new ZabbixWire.FakeSocket(mkIS());

		new ZabbixRequestHandler(socket).handleError(new ZabbixKeyException("błąd"));

		assertArrayEquals(frame("ZBX_NOTSUPPORTED\0błąd"), socket.out.toByteArray());
	}


	private static byte[] reply(String request) throws Exception {
		ZabbixKeyRegistry registry = new ZabbixKeyRegistry();
		registry.registerCore(new ZabbixKeyTestObjects.Sample());
		ExecutorService main = Executors.newSingleThreadExecutor();
		try {
			return ZabbixWire.reply(new ZabbixKeyDispatcher(registry, null, Runnable::run, main, 1000), request);
		} finally {
			main.shutdownNow();
		}
	}

	@Test
	public void testUnknownKeyRepliesNotSupportedWithReason() throws Exception {
		assertArrayEquals(frame("ZBX_NOTSUPPORTED\0unknown key"), reply("nosuch.key"));
	}

	@Test
	public void testKnownKeyReply() throws Exception {
		assertArrayEquals(frame("str:abc"), reply("t.str[abc]"));
	}

	@Test
	public void testWrongArgumentsReplyReason() throws Exception {
		assertArrayEquals(frame("ZBX_NOTSUPPORTED\0wrong number of arguments"), reply("t.two[abc]"));
	}

	@Test
	public void testNullResultAndKeyErrorReplyPlainNotSupported() throws Exception {
		assertArrayEquals(frame("ZBX_NOTSUPPORTED"), reply("t.null"));
		assertArrayEquals(frame("ZBX_NOTSUPPORTED"), reply("t.fail"));
	}
}
