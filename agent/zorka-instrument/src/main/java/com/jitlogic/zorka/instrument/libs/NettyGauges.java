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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.instrument.libs;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.ProbeGroup;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The Reactor Netty server gauges of {@code libs/webflux}: {@code netty.eventloop.pending_tasks} per loop group (the
 * sum of {@code pendingTasks()} of its loops, read on the collector thread) and {@code netty.server.connection.count}
 * per {@code server.port} (counted by Probes at accept and at close). Groups and channels are held weakly; nothing is
 * registered on the application's channels or groups.
 */
final class NettyGauges {

    private final Dyn dyn;
    private final GaugeMetric pending;
    private final GaugeMetric connections;

    /** Loop groups seen at {@code LoopResources}, weakly (identity: Netty groups do not override equals). */
    private final Map<Object, Boolean> groups = new WeakHashMap<Object, Boolean>();
    /** Accepted child channels to their port, weakly (Netty channels compare by identity). */
    private final Map<Object, String> channels = new WeakHashMap<Object, String>();
    private final ConcurrentHashMap<String, AtomicLong> counts = new ConcurrentHashMap<String, AtomicLong>();
    private Set<String> lastGroups = Collections.emptySet();

    NettyGauges(ProbeGroup group, Dyn dyn) {
        this.dyn = dyn;
        pending = group.metrics().gauge("netty.eventloop.pending_tasks", "{task}", "netty.eventloops",
            "netty.eventloop.group");
        connections = group.metrics().gauge("netty.server.connection.count", "{connection}",
            "netty.server.connections", "server.port");
        group.metrics().onCollect(this::collect);
    }

    /** A loop group returned by {@code LoopResources}: remembered once. */
    void group(Object group) {
        if (group != null) {
            synchronized (groups) {
                groups.put(group, Boolean.TRUE);
            }
        }
    }

    /** An accepted child channel: +1 for its local port. */
    void accepted(Object channel) {
        String port = port(channel);
        if (port == null) {
            return;
        }
        synchronized (channels) {
            if (channels.containsKey(channel)) {
                return;
            }
            channels.put(channel, port);
        }
        counter(port).incrementAndGet();
    }

    /** A channel became inactive: −1 for its port when it was counted at accept. */
    void inactive(Object channel) {
        if (channel == null) {
            return;
        }
        String port;
        synchronized (channels) {
            if (channels.isEmpty()) {
                return;
            }
            port = channels.remove(channel);
        }
        if (port != null) {
            counter(port).decrementAndGet();
        }
    }

    private AtomicLong counter(String port) {
        AtomicLong c = counts.get(port);
        if (c == null) {
            AtomicLong n = new AtomicLong();
            c = counts.putIfAbsent(port, n);
            if (c == null) {
                c = n;
            }
        }
        return c;
    }

    private String port(Object channel) {
        Object addr = channel != null ? dyn.call(channel, "localAddress") : null;
        return addr instanceof InetSocketAddress ? Integer.toString(((InetSocketAddress) addr).getPort()) : null;
    }

    /** Collector thread: sets both gauges. */
    void collect() {
        List<Object> live;
        synchronized (groups) {
            live = new ArrayList<Object>(groups.keySet());
        }
        Map<String, Long> sums = new HashMap<String, Long>();
        Map<Object, Boolean> seen = new IdentityHashMap<Object, Boolean>();
        for (Object g : live) {
            String label = null;
            long sum = 0;
            for (Object loop : dyn.each(g)) {
                if (loop == null || seen.put(loop, Boolean.TRUE) != null) {
                    continue;
                }
                if (label == null) {
                    label = label(dyn.field(loop, "thread"));
                }
                Object n = dyn.call(loop, "pendingTasks");
                if (n instanceof Number && ((Number) n).longValue() > 0) {
                    sum += ((Number) n).longValue();
                }
            }
            if (label != null) {
                Long prev = sums.get(label);
                sums.put(label, prev != null ? prev + sum : sum);
            }
        }
        for (Map.Entry<String, Long> e : sums.entrySet()) {
            pending.set(e.getValue(), e.getKey());
        }
        for (String old : lastGroups) {
            if (!sums.containsKey(old)) {
                pending.remove(old);
            }
        }
        lastGroups = new HashSet<String>(sums.keySet());
        for (Map.Entry<String, AtomicLong> e : counts.entrySet()) {
            connections.set(Math.max(0L, e.getValue().get()), e.getKey());
        }
    }

    /** @return the thread name without its {@code -<n>} suffix ({@code reactor-http-nio}), or null without a thread */
    static String label(Object thread) {
        if (!(thread instanceof Thread)) {
            return null;
        }
        String name = ((Thread) thread).getName();
        int dash = name.lastIndexOf('-');
        if (dash > 0 && dash < name.length() - 1) {
            for (int i = dash + 1; i < name.length(); i++) {
                if (!Character.isDigit(name.charAt(i))) {
                    return name;
                }
            }
            return name.substring(0, dash);
        }
        return name;
    }
}
