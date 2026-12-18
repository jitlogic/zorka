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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.integ.zabbix;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.ZorkaCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Calls one Zabbix Key method on the main executor, waits for it up to the request timeout and reports the result
 * to a callback. Counters, logging and error handling are those of the BSH worker.
 */
public class ZabbixKeyWorker implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(ZabbixKeyWorker.class);

    private final ExecutorService executor;
    private final long timeout;
    private final ZabbixKeyInfo key;
    private final Object[] args;
    private final String request;
    private final ZorkaCallback callback;

    /**
     * @param executor executor running the key method
     * @param timeout  request timeout in milliseconds
     * @param key      key to call
     * @param args     converted arguments
     * @param request  raw request (for logs)
     * @param callback receives the result or the error
     */
    public ZabbixKeyWorker(ExecutorService executor, long timeout, ZabbixKeyInfo key, Object[] args,
                           String request, ZorkaCallback callback) {
        this.executor = executor;
        this.timeout = timeout;
        this.key = key;
        this.args = args;
        this.request = request;
        this.callback = callback;
    }

    @Override
    public void run() {
        long t1 = System.nanoTime();

        Future<Object> future = executor.submit(new Callable<Object>() {
            @Override
            public Object call() throws Exception {
                return key.invoke(args);
            }
        });

        try {
            AgentDiagnostics.inc(AgentDiagnostics.AGENT_REQUESTS);
            callback.handleResult(future.get(timeout, TimeUnit.MILLISECONDS));
        } catch (InterruptedException e) {
            AgentDiagnostics.inc(AgentDiagnostics.AGENT_ERRORS);
            log.error("Executing Zabbix key '{}' has been interrupted.", request);
            callback.handleError(new RuntimeException("Request has been interrupted."));
            future.cancel(true);
        } catch (ExecutionException e) {
            AgentDiagnostics.inc(AgentDiagnostics.AGENT_ERRORS);
            log.error("Error executing Zabbix key '{}'", request, e);
            callback.handleError(e.getCause());
        } catch (TimeoutException e) {
            AgentDiagnostics.inc(AgentDiagnostics.AGENT_ERRORS);
            log.error("Timeout executing Zabbix key '{}'.", request);
            callback.handleError(e);
            future.cancel(true);
        }

        long t2 = System.nanoTime();
        AgentDiagnostics.inc(AgentDiagnostics.AGENT_TIME, t2 - t1);
    }
}
