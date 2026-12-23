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

package com.jitlogic.zorka.core.test.integ.support;

import com.jitlogic.zorka.common.util.JSONReader;
import com.jitlogic.zorka.common.util.JSONWriter;
import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckQueryItem;
import com.jitlogic.zorka.core.integ.zabbix.ActiveCheckResponse;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixUtils;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A Zabbix server for active agent tests: answers an active check request with the queued replies, then with the
 * given item keys, records every {@code agent data} request and acknowledges it.
 */
public class FakeZabbixActiveServer implements AutoCloseable {

    private final ServerSocket server;
    private final String activeChecks;
    private final List<String> agentData = new CopyOnWriteArrayList<String>();
    private final Queue<byte[]> replies = new ConcurrentLinkedQueue<byte[]>();
    private final AtomicInteger checkRequests = new AtomicInteger();

    /** @param keys keys of the items it serves (none: an empty item list) */
    public FakeZabbixActiveServer(String... keys) throws IOException {
        List<ActiveCheckQueryItem> items = new ArrayList<ActiveCheckQueryItem>();
        for (String key : keys) {
            ActiveCheckQueryItem itm = new ActiveCheckQueryItem();
            itm.setKey(key);
            itm.setDelay(30);
            items.add(itm);
        }
        ActiveCheckResponse resp = new ActiveCheckResponse();
        resp.setResponse("success");
        resp.setData(items);
        activeChecks = new JSONWriter(false).write(resp);

        server = new ServerSocket(0);
        Thread acceptor = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "test-zabbix-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    private void acceptLoop() {
        while (!server.isClosed()) {
            try (Socket s = server.accept()) {
                String body = ZabbixUtils.decode(s.getInputStream());
                byte[] reply = ZabbixUtils.zbx_format(activeChecks);
                if (body.contains("\"agent data\"")) {
                    agentData.add(body);
                    reply = ZabbixUtils.zbx_format("{\"response\":\"success\",\"info\":\"processed\"}");
                } else if (body.contains("\"active checks\"")) {
                    // count before poll: awaitReplies() relies on it
                    checkRequests.incrementAndGet();
                    byte[] queued = replies.poll();
                    if (queued != null) {
                        reply = queued;
                    }
                }
                s.getOutputStream().write(reply);
                s.getOutputStream().flush();
            } catch (Exception e) {
                // closed
            }
        }
    }

    public int port() {
        return server.getLocalPort();
    }

    /**
     * Queues raw replies (bytes as sent, so framed or not) for the next active check requests, one each. An empty
     * array closes the connection without a reply.
     */
    public void queueReplies(byte[]... raw) {
        replies.addAll(Arrays.asList(raw));
    }

    /**
     * Waits until every queued reply is sent and the agent has asked again, so it is done with all of them.
     *
     * @return false when that did not happen in time
     */
    public boolean awaitReplies(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!replies.isEmpty()) {
            if (System.currentTimeMillis() >= deadline) {
                return false;
            }
            Thread.sleep(50);
        }
        int last = checkRequests.get();
        while (checkRequests.get() == last) {
            if (System.currentTimeMillis() >= deadline) {
                return false;
            }
            Thread.sleep(50);
        }
        return true;
    }

    /** Bodies of the {@code agent data} requests received so far. */
    public List<String> agentData() {
        return new ArrayList<String>(agentData);
    }

    /**
     * Waits for an item with the given key in the agent data received.
     *
     * @return the item as parsed JSON (host, key, value, state, ...), or null when it did not arrive in time
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> awaitItem(String key, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        do {
            for (String body : agentData) {
                Map<String, Object> req = (Map<String, Object>) new JSONReader().read(body);
                for (Object o : (List<Object>) req.get("data")) {
                    Map<String, Object> item = (Map<String, Object>) o;
                    if (key.equals(item.get("key"))) {
                        return item;
                    }
                }
            }
            Thread.sleep(50);
        } while (System.currentTimeMillis() < deadline);
        return null;
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
