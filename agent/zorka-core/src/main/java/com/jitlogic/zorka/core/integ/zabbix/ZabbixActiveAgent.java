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


import com.jitlogic.zorka.common.util.AgentThreadFactory;
import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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

    /** Interval between fetching new item list from Zabbix. */
	private long activeCheckInterval;

    /** Interval between sender cycles */
	private long senderInterval;


	private int maxBatchSize;


	private int maxCacheSize;


	/* Connection Settings */
	/** The server in use; null while no address of the settings can be used, and never null again after that. */
	private volatile ServerAddress server;
	private volatile Socket socket;

	/** Set while a server name of the settings does not resolve: it is tried again at every check interval. */
	private volatile boolean retryAddress;
	/** The problems of the addresses that are logged already, so that trying again does not repeat them. */
	private Set<String> reportedProblems;


	/* Scheduler Management */
	private ScheduledExecutorService scheduler;
	private HashMap<ActiveCheckQueryItem, ScheduledFuture<?>> runningTasks;
	private ConcurrentLinkedQueue<ActiveCheckResult> resultsQueue;
	private ZabbixActiveSenderTask sender;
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

		this.scheduler = scheduledExecutorService;

		this.dispatcher = dispatcher;


		if (null != config.stringCfg(prefix + ".host_metadata", null)) {
		    throw new ZorkaRuntimeException("Config key " + config.nameOf(prefix + ".host_metadata")
                + " is not supported anymore.  Use " + config.nameOf(prefix + ".metadata") + " instead.");
        }

		setup();
	}


	protected void setup() {
		log.debug("ZabbixActive setup...");

		/* Message */
		ZabbixUtils.setMaxRequestLength(config.intCfg(prefix + ".message.size", 16384));
		
		/* Active Check: Interval, message+hostname */ 
		activeCheckInterval = config.intCfg(prefix + ".check.interval", 120);
		agentHost = config.stringCfg("zorka.hostname", null);

		/* Zabbix Server address */
		reportedProblems = Collections.emptySet();
		chooseServerAddress(false);
		logServerAddress();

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


	private void logServerAddress() {
		ServerAddress used = server;
		if (used != null) {
			log.info("ZabbixActive Agent ({}) will send Active Checks to {}:{} every {} seconds",
				agentHost, used.addr, used.port, activeCheckInterval);
		}
	}


	/** An address of the settings with its host resolved. */
	private static final class ServerAddress {
		private final String text;
		private final InetAddress addr;
		private final int port;

		private ServerAddress(String text, InetAddress addr, int port) {
			this.text = text;
			this.addr = addr;
			this.port = port;
		}
	}


	/**
	 * Chooses the server: {@code zabbix.active.server.addr}, or else the first entry of the list
	 * {@code zabbix.server.addr} that is not this machine, or its first one when all are. An entry that cannot be used
	 * is reported and passed over, and a remote address is not given up for a local one while an entry cannot be used.
	 * Runs at start, on a reload, and again at every check interval while a name does not resolve.
	 *
	 * @param retry the main thread tries again: the choice is dropped if the agent was stopped meanwhile
	 * @return true when another address is in use now
	 */
	private boolean chooseServerAddress(boolean retry) {
		String key = prefix + ".server.addr";
		String value = config.stringCfg(key, null);
		boolean oneAddress = value != null;
		List<String> entries = Collections.singletonList(value);
		if (!oneAddress) {
			key = "zabbix.server.addr";
			value = config.stringCfg(key, "127.0.0.1");
			entries = config.listCfg(key, "127.0.0.1");
			if (entries.isEmpty()) {
				entries = Collections.singletonList(""); // the loopback, as an empty host is
			}
		}

		ServerAddress chosen = null;
		boolean chosenLocal = false;
		// by what is said about them: a wrong zabbix.server.port is one problem, however many entries take it
		Map<String, Exception> problems = new LinkedHashMap<String, Exception>();

		for (String entry : entries) {
			String which = entries.size() > 1 ? "'" + entry + "': " : "";
			try {
				if (oneAddress && entry.indexOf(',') >= 0) {
					throw new IllegalArgumentException("this setting takes one address, not a list");
				}
				ServerAddress address = serverAddress(entry);
				boolean local = isLocal(address.addr);
				if (chosen == null || !local) {
					chosen = address;
					chosenLocal = local;
				}
				if (!local) {
					break;
				}
			} catch (UnknownHostException e) {
				problems.put(which + "the name does not resolve", e);
			} catch (IllegalArgumentException e) {
				String reason = e.getMessage();
				problems.put(reason.startsWith(config.nameOf("zabbix.server.port")) ? reason : which + reason, e);
			}
		}

		synchronized (this) {
			if (retry && !owns()) {
				return false;
			}
			boolean keep = server != null
				&& (chosen == null || !problems.isEmpty() && chosenLocal && !isLocal(server.addr));
			retryAddress = anyUnresolved(problems);
			reportProblems(key, value, problems, keep ? null : chosen, retry);
			if (keep || chosen == null) {
				return false;
			}
			boolean changed = server == null || !chosen.addr.equals(server.addr) || chosen.port != server.port;
			if ((changed || !retry) && entries.size() > 1) {
				log.info("Active checks go to '{}', chosen from {} = '{}'", chosen.text, config.nameOf(key), value);
			}
			server = chosen;
			return changed;
		}
	}


	/** Whether a name may resolve later; anything else stays wrong until the settings are reloaded. */
	private static boolean anyUnresolved(Map<String, Exception> problems) {
		for (Exception e : problems.values()) {
			if (e instanceof UnknownHostException) {
				return true;
			}
		}
		return false;
	}


	/**
	 * Logs the addresses that cannot be used, each problem once for as long as it lasts.
	 *
	 * @param used the address to be used from now on, null when there is none or the previous one stays
	 */
	private void reportProblems(String key, String value, Map<String, Exception> problems, ServerAddress used,
								boolean retry) {
		String outcome = used != null ? "Using '" + used.text + "'"
			: server != null ? "Keeping the previous address " + server.text + " (" + server.addr + ":" + server.port + ")"
			: "No server to talk to";

		if (!retry && !problems.isEmpty()) {
			AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
		}
		for (Map.Entry<String, Exception> problem : problems.entrySet()) {
			if (!reportedProblems.contains(problem.getKey())) {
				String again = problem.getValue() instanceof UnknownHostException
					? "; will try again every " + activeCheckInterval + " seconds" : "";
				log.error("Cannot use {} = '{}': {}. {}{}",
					config.nameOf(key), value, problem.getKey(), outcome, again, problem.getValue());
			}
		}
		reportedProblems = problems.keySet();
	}


	/**
	 * Resolves {@code host}, {@code host:port}, an IPv6 address or {@code [IPv6 address]:port}. Without a port,
	 * {@code zabbix.server.port} is used.
	 *
	 * @throws IllegalArgumentException with the reason, when there is no usable port
	 */
	private ServerAddress serverAddress(String text) throws UnknownHostException {
		String host = text;
		String port = "";
		int colon = text.indexOf(':');
		int bracket = text.indexOf(']');
		if (text.startsWith("[") && bracket > 0) {
			host = text.substring(1, bracket);
			String rest = text.substring(bracket + 1);
			port = rest.startsWith(":") ? rest.substring(1) : rest;
		} else if (colon >= 0 && colon == text.lastIndexOf(':')) {
			// more than one colon: an IPv6 address, which takes a port only in brackets
			host = text.substring(0, colon);
			port = text.substring(colon + 1);
		}

		InetAddress addr = resolve(host.trim());

		String portName = "the port";
		if (port.isEmpty()) {
			port = config.stringCfg("zabbix.server.port", "");
			if (port.isEmpty()) {
				port = "10051";
			}
			portName = config.nameOf("zabbix.server.port") + " = '" + port + "'";
		}

		int number;
		try {
			number = Integer.parseInt(port);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(portName + " is not a number", e);
		}
		if (number < 1 || number > 65535) {
			throw new IllegalArgumentException(portName + " is out of range");
		}

		return new ServerAddress(text, addr, number);
	}


	/** Resolves a host of the server address (tests make names resolve, or not). */
	protected InetAddress resolve(String host) throws UnknownHostException {
		return InetAddress.getByName(host);
	}


	/** Whether the address is this machine's: its loopback, the wildcard, or one of its interfaces'. */
	protected boolean isLocal(InetAddress addr) {
		if (addr.isLoopbackAddress() || addr.isAnyLocalAddress()) {
			return true;
		}
		try {
			return NetworkInterface.getByInetAddress(addr) != null;
		} catch (SocketException e) {
			log.debug("Cannot list network interfaces", e);
			return false;
		}
	}


	public void start() {
		log.debug("ZabbixActive start...");

		if (!running) {
			running = true;
			thread = AgentThreadFactory.newThread(this);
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


		ServerAddress used = server;
		if (used != null) {
			try {
				socket = new Socket(used.addr, used.port);
				log.info("Successfuly connected to {}", used.text);
			} catch (IOException e) {
				log.error("Failed to connect to {}. Will try to connect later.", used.text, e);
			} finally {
				close();
			}
		}

		log.debug("ZabbixActive Scheduling sender task");
		scheduleTasks();

		while (owns()) {
			if (retryAddress) {
				retryServerAddress();
			}

			if (server != null) {
				refreshActiveChecks();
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

	/** Looks up the addresses of the settings again, while a server name does not resolve. */
	private void retryServerAddress() {
		try {
			if (chooseServerAddress(true)) {
				logServerAddress();
				scheduleTasks(); // the sender task holds the address it was created with
			}
		} catch (RuntimeException e) {
			// safety net: a failing retry must not end the thread, nor the checks of the address in use
			log.error("Cannot look up the Zabbix server again", e);
		}
	}

	/** Asks the server for the items to check and schedules them. */
	private void refreshActiveChecks() {
		ServerAddress used = server;
		try {
			log.debug("ZabbixActive Refreshing Active Check");

			// a local: stop() clears the field from another thread
			Socket s = new Socket(used.addr, used.port);
			socket = s;
			s.setSoTimeout(readTimeout());
			ZabbixActiveRequest request = new ZabbixActiveRequest(s, config);

			// send Active Check Message 
			request.sendActiveMessage(agentHost, config.stringCfg(prefix + ".metadata", ""));

			// get requests for metrics
			ActiveCheckResponse response = request.getActiveResponse();

			if (response == null) {
				log.warn("No usable active checks from {}, will ask again in {} seconds",
					used.text, activeCheckInterval);
			} else {
				log.debug("ZabbixActive response.toString() {}", response.toString());

				if (response.getData() == null) {
					response.setData(new ArrayList<ActiveCheckQueryItem>());
				}
				// Schedule all requests
				scheduleTasks(response);
			}
		} catch (IOException e) {
			log.error("Failed to connect to {}", used.text, e);
		} catch (RuntimeException e) {
			// safety net: a failure while scheduling must not end the thread
			log.error("Cannot process active checks from {}", used.text, e);
		} finally {
			close();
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
			log.warn("Skipping active checks from {} without a key or a usable delay: {}", server.text, skipped);
		}

		return usable;
	}

	private synchronized void scheduleTasks() {
		if (!owns()) {
			return;
		}
		if (senderTask != null) {
			sender.retire(); // the cancel does not stop a run that has begun
			senderTask.cancel(true);
		}
		if (cleanerTask != null) {
			cleanerTask.cancel(true);
		}
		ServerAddress used = server;
		if (used != null) {
			sender = new ZabbixActiveSenderTask(used.addr, used.port, resultsQueue, maxBatchSize,
				readTimeout(), config);
			senderTask = scheduler.scheduleAtFixedRate(sender, senderInterval, senderInterval, TimeUnit.SECONDS);
		}
		
		ZabbixActiveCleanerTask cleaner = new ZabbixActiveCleanerTask(resultsQueue, maxCacheSize);
		cleanerTask = scheduler.scheduleAtFixedRate(cleaner, senderInterval*2, senderInterval*2, TimeUnit.SECONDS);
	}
}