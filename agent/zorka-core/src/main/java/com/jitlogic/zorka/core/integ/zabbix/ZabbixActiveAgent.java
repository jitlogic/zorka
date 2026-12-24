/*
 * Copyright 2014 Daniel Makoto Iguchi <daniel.iguchi@gmail.com>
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


import com.jitlogic.zorka.common.util.AgentThread;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.util.ZorkaRuntimeException;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Zabbix Active Agent integrates Zorka with Zabbix server. It handles incoming zabbix
 * requests and answers them through the Zabbix Key dispatcher.
 *
 * @author 
 */
public class ZabbixActiveAgent implements Runnable, ZorkaService {

	/* Logger */
	private final Logger log = LoggerFactory.getLogger(ZabbixActiveAgent.class);


	/* Thread */
	private volatile Thread thread;
	private volatile boolean running;


	/* Agent Settings */
	private String prefix;
	private ZorkaConfig config;

    /** Hostname agent advertises itself to zabbix. */
	private String agentHost;
	private String activeIpPort;

    /** Interval between fetching new item list from Zabbix. */
	private long activeCheckInterval;

    /** Interval between sender cycles */
	private long senderInterval;


	private int maxBatchSize;


	private int maxCacheSize;


	/* Connection Settings */
	private InetAddress activeAddr;
	private int activePort;
	private int defaultPort;
	private volatile Socket socket;


	/* Scheduler Management */
	private ScheduledExecutorService scheduler;
	private HashMap<ActiveCheckQueryItem, ScheduledFuture<?>> runningTasks;
	private ConcurrentLinkedQueue<ActiveCheckResult> resultsQueue;
	private ScheduledFuture<?> senderTask;
	private ScheduledFuture<?> cleanerTask;

	/* Zabbix Key dispatcher */
	private ZabbixKeyDispatcher dispatcher;



	/**
	 * Creates zabbix active agent.
	 */
	public ZabbixActiveAgent(ZorkaConfig config, ZabbixKeyDispatcher dispatcher, ScheduledExecutorService scheduledExecutorService) {
		this.prefix = "zabbix.active";
		this.config = config;
		this.defaultPort = 10051;

		this.scheduler = scheduledExecutorService;

		this.dispatcher = dispatcher;


		if (null != config.stringCfg(prefix + ".host_metadata", null)) {
		    throw new ZorkaRuntimeException("Config key " + prefix + ".host_metadata is not supported anymore. "
                + " Use " + prefix + ".metadata instead.");
        }

		setup();
	}


	protected void setup() {
		log.debug("ZabbixActive setup...");

		setupServerAddress();

		/* Message */
		ZabbixUtils.setMaxRequestLength(config.intCfg(prefix + ".message.size", 16384));
		
		/* Active Check: Interval, message+hostname */ 
		activeCheckInterval = config.intCfg(prefix + ".check.interval", 120);
		agentHost = config.stringCfg("zorka.hostname", null);

		log.info("ZabbixActive Agent ({}) will send Active Checks to {}:{} every {} seconds",
			agentHost, activeAddr, activePort, activeCheckInterval);

		senderInterval = config.intCfg(prefix + ".sender.interval", 60);
		maxBatchSize = config.intCfg(prefix + ".batch.size", 10);
		maxCacheSize = config.intCfg(prefix + ".cache.size", 150);
		log.info("ZabbixActive Agent ({}) will send up to {} metrics every {} seconds. "
				+ " Agent will persist up to {} metrics per {} seconds, exceeding records will be discarded.",
			agentHost, maxBatchSize, senderInterval, maxCacheSize, (senderInterval*2));

		/* scheduler's infra */
		runningTasks = new HashMap<ActiveCheckQueryItem, ScheduledFuture<?>>();
		resultsQueue = new ConcurrentLinkedQueue<ActiveCheckResult>();
	}


	/**
	 * Reads the server address. Its text, host and port change together, and after a reload only when the new value is
	 * usable: the name resolves and the port is a number.
	 */
	private void setupServerAddress() {
		String key = prefix + ".server.addr";
		String value = config.stringCfg(key, null);
		if (value == null) {
			key = "zabbix.server.addr";
			value = config.stringCfg(key, "127.0.0.1:10051");
		}

		boolean hasPrevious = activeAddr != null;
		String[] ipPort = value.split(":", -1);
		InetAddress addr = null;
		int port = defaultPort;
		String problem = null;
		try {
			if (ipPort.length > 1 && ipPort[1].length() > 0) {
				port = Integer.parseInt(ipPort[1]);
			}
			addr = InetAddress.getByName(ipPort[0].trim());
			if (hasPrevious && (port < 0 || port > 65535)) {
				problem = "the port is out of range";
			}
		} catch (NumberFormatException e) {
			if (!hasPrevious) {
				throw e;
			}
			problem = "the port is not a number";
		} catch (UnknownHostException e) {
			problem = "the name does not resolve";
		}

		if (problem != null) {
			AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
			if (hasPrevious) {
				log.error("Cannot use {} = '{}': {}. Keeping the previous address {} ({}:{})",
						key, value, problem, activeIpPort, activeAddr, activePort);
				return;
			}
			log.error("Cannot parse {} in zorka.properties: {}", key, problem);
		}

		activeIpPort = value;
		activeAddr = addr; // null when there is no previous address and the name does not resolve
		activePort = port;
	}


	public void start() {
		log.debug("ZabbixActive start...");

		if (!running) {
			running = true;
			thread = new AgentThread(this);
			thread.setName("ZORKA-" + prefix + "-main");
			thread.setDaemon(true);
			thread.start();
		}
		
	}


	/**
	 * Stops the main thread (waits for it up to 1 s) and cancels every task it scheduled.
	 */
	public void stop() {
		log.debug("ZabbixActive stop...");
		if (running) {
			running = false;
			synchronized (this) {
				log.debug("ZabbixActive cancelling sender and cleaner tasks...");
				if (senderTask != null) {
					senderTask.cancel(true);
					senderTask = null;
				}
				if (cleanerTask != null) {
					cleanerTask.cancel(true);
					cleanerTask = null;
				}

				log.debug("ZabbixActive cancelling all active check tasks...");
				for (Map.Entry<ActiveCheckQueryItem,ScheduledFuture<?>> e : runningTasks.entrySet()) {
					e.getValue().cancel(true);
				}
				runningTasks.clear();
			}

			log.debug("ZabbixActive clearing dataQueue...");
			resultsQueue.clear();

			log.debug("ZabbixActive closing socket...");
			close();

			Thread t = thread;
			if (t != null && t != Thread.currentThread()) {
				t.interrupt();
				try {
					t.join(1000);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				if (t.isAlive()) {
					log.warn("ZORKA-{} thread didn't stop after 1000 milliseconds.", prefix);
				}
			}
		}
	}


	public void restart() {
		log.debug("ZabbixActive restart...");
		setup();
		start();
	}


	@Override
	public void shutdown() {
		log.info("Shutting down {} agent ...", prefix);
		stop();
		close();
	}

	private void close() {
		// read once: stop() and the main thread may close at the same time
		Socket s = socket;
		if (s != null) {
			try {
				s.close();
			} catch (IOException e) {
				log.error("Error closing zabbix.active socket", e);
			}
			socket = null;
		}
	}


	@Override
	public void run() {
		try {
			runLoop();
		} finally {
			if (thread == Thread.currentThread()) {
				thread = null;
			}
		}
	}

	/**
	 * True while the calling thread is the agent's current main thread. A thread that outlived stop()
	 * (stuck in a connect that ignores interrupts) is no longer the owner after a restart and must quit.
	 */
	private boolean owns() {
		return running && thread == Thread.currentThread();
	}

	/** Milliseconds the main thread waits before it first connects (tests lower it). */
	protected long startDelay() {
		return 10000;
	}

	/** Seconds an item waits before its first evaluation (tests lower it). */
	protected long itemStartDelay() {
		return 5;
	}

	/** Milliseconds a read from the server may block (tests lower it). */
	protected int readTimeout() {
		return 30000;
	}

	private void runLoop() {
		log.debug("ZabbixActive run ... ");

        try {
            log.debug("Waiting for rest of script to start ...");
            Thread.sleep(startDelay());  // TODO initFinished method should be implemented here ...
        } catch (InterruptedException e) {
            if (owns()) {
                log.error("Interrupted when sleeping.");
            }
        }

        if (!owns()) {
            return;
        }


        try {
			socket = new Socket(activeAddr, activePort);
			log.info("Successfuly connected to {}", activeIpPort);
		} catch (IOException e) {
			log.error("Failed to connect to {}. Will try to connect later.", activeIpPort, e);
		} finally {
			close();
		}

		log.debug("ZabbixActive Scheduling sender task");
		scheduleTasks();

		while (owns()) {
			try {
				log.debug("ZabbixActive Refreshing Active Check");

				// a local: stop() clears the field from another thread
				Socket s = new Socket(activeAddr, activePort);
				socket = s;
				s.setSoTimeout(readTimeout());
				ZabbixActiveRequest request = new ZabbixActiveRequest(s, config);

				// send Active Check Message 
				request.sendActiveMessage(agentHost, config.stringCfg(prefix + ".metadata", ""));

				// get requests for metrics
				ActiveCheckResponse response = request.getActiveResponse();

				if (response == null) {
					log.warn("No usable active checks from {}, will ask again in {} seconds",
						activeIpPort, activeCheckInterval);
				} else {
					log.debug("ZabbixActive response.toString() {}", response.toString());

					if (response.getData() == null) {
						response.setData(new ArrayList<ActiveCheckQueryItem>());
					}
					// Schedule all requests
					scheduleTasks(response);
				}
			} catch (IOException e) {
				log.error("Failed to connect to {}", activeIpPort, e);
			} catch (RuntimeException e) {
				// safety net: a failure while scheduling must not end the thread
				log.error("Cannot process active checks from {}", activeIpPort, e);
			} finally {
				close();
			}
			
			try {
				Thread.sleep(activeCheckInterval * 1000L);
			} catch (InterruptedException e) {
				if (owns()) {
					log.error("Failed to sleep", e);
				}
			}
		}
	}

	private synchronized void scheduleTasks(ActiveCheckResponse checkData) {
		if (!owns()) {
			return;
		}

		Set<ActiveCheckQueryItem> newTasks = usableItems(checkData);
		Set<ActiveCheckQueryItem> tasksToInsert = new HashSet<ActiveCheckQueryItem>(newTasks);
		Set<ActiveCheckQueryItem> tasksToDelete = new HashSet<ActiveCheckQueryItem>(runningTasks.keySet());

		log.debug("ZabbixActive - schedule Tasks: {}", checkData.toString());

		// Configuring: Insert = New - Running(=tasksToDelete antes da alteração)
		tasksToInsert.removeAll(tasksToDelete);
		
		// Configuring: Delete = Running - New; 
		tasksToDelete.removeAll(newTasks);
		
		// Delete Tasks
		for (ActiveCheckQueryItem task : tasksToDelete) {
			ScheduledFuture<?> taskHandler = runningTasks.remove(task);
			taskHandler.cancel(false);
		}

		// Insert Tasks
		for (ActiveCheckQueryItem task : tasksToInsert) {
			if (dispatcher.accepts(task.key)) {
				ZabbixActiveTask zabbixActiveTask = new ZabbixActiveTask(agentHost, task, dispatcher, resultsQueue);
				ScheduledFuture<?> taskHandler = scheduler.scheduleAtFixedRate(zabbixActiveTask, itemStartDelay(), task.getDelay(), TimeUnit.SECONDS);
				log.debug("ZabbixActive - task: {}", task.toString());
				runningTasks.put(task, taskHandler);
			}
		}
		log.debug("ZabbixActive - new scheduled tasks: {}", tasksToInsert.size());
		log.debug("ZabbixActive - deleted old tasks: {}", tasksToDelete.size());
		
	}

	/**
	 * Items of a reply that can be scheduled: those with a key and a usable delay. The others are named in one warning.
	 */
	private Set<ActiveCheckQueryItem> usableItems(ActiveCheckResponse checkData) {
		Set<ActiveCheckQueryItem> usable = new HashSet<ActiveCheckQueryItem>();
		List<String> skipped = new ArrayList<String>();

		// as List<?>: the parser puts whatever the reply holds into the list, not only items
		for (Object entry : (List<?>) checkData.getData()) {
			if (entry instanceof ActiveCheckQueryItem) {
				ActiveCheckQueryItem item = (ActiveCheckQueryItem) entry;
				if (item.getKey() != null && item.getDelay() > 0) {
					usable.add(item);
					continue;
				}
			}
			skipped.add(String.valueOf(entry));
		}

		if (!skipped.isEmpty()) {
			log.warn("Skipping active checks from {} without a key or a usable delay: {}", activeIpPort, skipped);
		}

		return usable;
	}

	private synchronized void scheduleTasks() {
		if (!owns()) {
			return;
		}
		if (senderTask != null) {
			senderTask.cancel(true);
		}
		if (cleanerTask != null) {
			cleanerTask.cancel(true);
		}
		ZabbixActiveSenderTask sender = new ZabbixActiveSenderTask(activeAddr, activePort, resultsQueue, maxBatchSize,
			readTimeout(), config);
		senderTask = scheduler.scheduleAtFixedRate(sender, senderInterval, senderInterval, TimeUnit.SECONDS);
		
		ZabbixActiveCleanerTask cleaner = new ZabbixActiveCleanerTask(resultsQueue, maxCacheSize);
		cleanerTask = scheduler.scheduleAtFixedRate(cleaner, senderInterval*2, senderInterval*2, TimeUnit.SECONDS);
	}
}