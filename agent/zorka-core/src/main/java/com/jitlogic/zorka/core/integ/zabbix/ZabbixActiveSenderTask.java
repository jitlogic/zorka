/*
 * Copyright 2014 Daniel Makoto Iguchi <daniel.iguchi@gmail.com>
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.integ.zabbix;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ZabbixActiveSenderTask implements Runnable {
	/**
	 * Logger
	 */
	private static final Logger log = LoggerFactory.getLogger(ZabbixActiveSenderTask.class);

	private InetAddress serverAddr;
	private int serverPort;

	private ConcurrentLinkedQueue<ActiveCheckResult> responseQueue;

	private long clock;

	private int maxBatchSize;

	/** Milliseconds a read from the server may block. */
	private final int readTimeout;

	private final String _SUCCESS = "success";

	private ZorkaConfig config;

	/** Set once the agent talks to another server: what enters the queue from then on is not for this one. */
	private volatile boolean retired;

	public ZabbixActiveSenderTask(InetAddress serverAddr, int serverPort,
								  ConcurrentLinkedQueue<ActiveCheckResult> responseQueue,
								  int maxBatchSize, int readTimeout, ZorkaConfig config){
		this.serverAddr = serverAddr;
		this.serverPort = serverPort;
		this.responseQueue = responseQueue;
		this.maxBatchSize = maxBatchSize;
		this.readTimeout = readTimeout;
		this.config = config;
	}

	/** Called before results for another server can enter the queue; a cancel does not stop a run that has begun. */
	void retire() {
		retired = true;
	}

	@Override
	public void run() {
		log.debug("ZabbixActiveSender run...");
		Socket socket = null;
		try {
			clock = (new Date()).getTime() / 1000L;

			socket = new Socket(serverAddr, serverPort);
			socket.setSoTimeout(readTimeout);
			ZabbixActiveRequest request = new ZabbixActiveRequest(socket, config);

			/* copy cache; the cleaner may drop results meanwhile */
			ArrayList<ActiveCheckResult> results = new ArrayList<ActiveCheckResult>();
			Iterator<ActiveCheckResult> iterator = responseQueue.iterator();
			while (results.size() < maxBatchSize && iterator.hasNext()) {
				results.add(iterator.next());
			}

			/* after the copy, not before: not retired yet means that all of the copy was there before the change */
			if (retired) {
				log.debug("ZabbixActiveSender retired, leaving {} items to its successor", results.size());
				return;
			}

			log.debug("ZabbixActiveSender {} items cached", results.size());

			if (results.size() > 0) {
				/* send message */
				String message = ZabbixUtils.createAgentData(results, clock);

				request.send(message);
				log.debug("ZabbixActiveSender message sent: {}", message);

				/* verify OK */
				String response = request.getReq();
				if (response == null) {
					log.warn("Incomplete reply to agent data, will send the results again");
				} else if (response.contains(_SUCCESS)) {
					/* remove what was sent: the cleaner may have dropped some of it already */
					responseQueue.removeAll(results);
					log.debug("ZabbixActiveSender {} items removed from cache", results.size());
				}
			}
		} catch (IOException e) {
			if (log.isDebugEnabled()) {
				log.debug("Failed to run ZabbixActiveSenderTask, IO Exception {}", e.getMessage(), e);
			}
			else {
				log.warn("Failed to run ZabbixActiveSenderTask, IO Exception {}", e.getMessage());
			}
		} catch (Exception e) {
			log.error("Failed to run ZabbixActiveSenderTask", e);
		} finally {
			log.debug("ZabbixActiveSender finished");
			if (socket != null) {
				try {
					socket.close();
				} catch (IOException e) {
					log.error("Error closing socket: ", e);
				} finally {
					socket = null;
				}
			}
		}
	}

}
