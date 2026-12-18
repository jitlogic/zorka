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
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixConnectionHandler;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.ZabbixKeyTestObjects;
import org.junit.Test;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixRequestHandler;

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


	/** A socket reading a prepared request and collecting the reply. */
	private static class FakeSocket extends Socket {
		private final InputStream in;
		final ByteArrayOutputStream out = new ByteArrayOutputStream();

		FakeSocket(InputStream in) {
			this.in = in;
		}

		@Override
		public InputStream getInputStream() {
			return in;
		}

		@Override
		public OutputStream getOutputStream() {
			return out;
		}
	}

	private static byte[] reply(String request) throws Exception {
		ZabbixKeyRegistry registry = new ZabbixKeyRegistry();
		registry.registerCore(new ZabbixKeyTestObjects.Sample());
		ExecutorService main = Executors.newSingleThreadExecutor();
		try {
			ZabbixKeyDispatcher d = new ZabbixKeyDispatcher(registry, null, Runnable::run, main, 1000, null);
			byte[] hdr = {'Z', 'B', 'X', 'D', 1, (byte) request.length(), 0, 0, 0, 0, 0, 0, 0};
			byte[] req = new byte[hdr.length + request.length()];
			System.arraycopy(hdr, 0, req, 0, hdr.length);
			System.arraycopy(request.getBytes("ISO-8859-1"), 0, req, hdr.length, request.length());
			FakeSocket socket = new FakeSocket(new ByteArrayInputStream(req));
			new ZabbixConnectionHandler(d).getSession(socket).run();
			return socket.out.toByteArray();
		} finally {
			main.shutdownNow();
		}
	}

	private static byte[] frame(String body) throws Exception {
		byte[] b = body.getBytes("ISO-8859-1");
		byte[] rslt = new byte[13 + b.length];
		byte[] hdr = {'Z', 'B', 'X', 'D', 1, (byte) b.length, 0, 0, 0, 0, 0, 0, 0};
		System.arraycopy(hdr, 0, rslt, 0, hdr.length);
		System.arraycopy(b, 0, rslt, 13, b.length);
		return rslt;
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
