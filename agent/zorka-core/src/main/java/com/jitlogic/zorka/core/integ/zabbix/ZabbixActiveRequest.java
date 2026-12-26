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

package com.jitlogic.zorka.core.integ.zabbix;


import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.regex.Pattern;

import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Zabbix Active Request is used by Zabbix Active Agent to 
 * send a request to a Zabbix Server and receive a response
 */
public class ZabbixActiveRequest {

	/**
	 * Logger
	 */
	private static final Logger log = LoggerFactory.getLogger(ZabbixActiveRequest.class);

	/**
	 * Socket with established server connection.
	 */
	private Socket socket;

	/**
	 * Request string
	 */
	private ArrayList<String> reqs = new ArrayList<String>();

	/**
	 * Timestamps of beginning and end of request handling.
	 */
	private volatile long tStart, tStop;

	/**
	 * Value returned if the key returns null or fails.
	 */
	public static final String ZBX_NOTSUPPORTED = "ZBX_NOTSUPPORTED";

	/**
	 * Regular expression to extract "key" groups
	 */
	private static String regex = "\"key\"\\s*:\\s*\"([^\\]]+])";

	/**
	 * Compiled pattern to extract "keys" from string requests  
	 */
	private static Pattern pattern = Pattern.compile(regex);

	int port;

	private final ZorkaConfig config;

	/**
	 * Standard constructor
	 *
	 * @param socket open socket (result from ServerSocket.accept())
	 */
	public ZabbixActiveRequest(Socket socket, ZorkaConfig config) {
		this.socket = socket;
		this.config = config;
		this.tStart = System.nanoTime();
		this.port = config.intCfg("zabbix.listen.port", 10055);

		AgentDiagnostics.inc(AgentDiagnostics.ZABBIX_REQUESTS);
	}


	/*
	 * SENDERS
	 */


	/**
	 * Sends message
	 *
	 * @param message response value
	 * @throws IOException if I/O error occurs
	 */
	public void send(String message) throws IOException {
		byte[] buf = ZabbixUtils.zbx_format(message);
		log.debug("Zorka send: {}", new String(buf));

		OutputStream out = socket.getOutputStream();
		out.write(buf);
		out.flush();
	} // send()

	/**
	 * Sends Active Message
	 *
	 * @param host destination host
	 * @throws IOException if I/O error occurs
	 */
	public void sendActiveMessage(String host, String hostMetadata) throws IOException {
		String message = ZabbixUtils.createActiveCheck(host, port, hostMetadata);
		send(message);
	} // send()


	/*
	 * RECEIVERS
	 */

	/**
	 * Get and decode a Zabbix Request
	 */
	public String getReq() throws IOException {
		String s = null;
		if (reqs.isEmpty()) {
			s = ZabbixUtils.decode(socket.getInputStream());
			log.debug("Zorka get: {}", s);
		}
		return s;
	} // getReq()

	/**
	 * Get and decode an Active Check response
	 *
	 * @return the response, or null when the server closed the connection before a whole reply, sent one longer than
	 * {@code zabbix.active.message.size}, or sent one that cannot be read or parsed (those are logged)
	 */
	public ActiveCheckResponse getActiveResponse() {
		ActiveCheckResponse response = null;
		if (reqs.isEmpty()) {
			try {
				String reply = getReq();
				if (reply == null) {
					log.error("Active check response is incomplete or longer than "
							+ config.nameOf("zabbix.active.message.size"));
				} else {
					response = new JSONReader().read(reply, ActiveCheckResponse.class);
				}
			} catch (IOException | RuntimeException e) {
				log.error("Error parsing active response", e);
			}
		}
		
		return response;
	}

}
