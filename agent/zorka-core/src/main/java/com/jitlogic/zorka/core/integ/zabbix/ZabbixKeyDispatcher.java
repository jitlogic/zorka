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

import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.ext.Extension;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/**
 * Answers Zabbix requests with Zabbix Keys: parse, look up in the {@link ZabbixKeyRegistry}, convert arguments and
 * run the key method. Requests it cannot answer go to the {@link Fallback} (BSH, until it is removed). It sees the
 * registry only: a request never creates a Module.
 */
public class ZabbixKeyDispatcher {

    /** Handles what the Zabbix Keys do not: a request for an unknown key or one with bad syntax. */
    public interface Fallback {
        void exec(String request, ZorkaCallback callback);
    }

    private final ZabbixKeyRegistry registry;
    private final String prefix;
    private final Executor connExecutor;
    private final ExecutorService mainExecutor;
    private final long timeout;
    private final Fallback fallback;

    /**
     * @param registry     keys
     * @param prefix       {@code zorka.prefix} or null
     * @param connExecutor runs workers (they wait for results)
     * @param mainExecutor runs key methods
     * @param timeout      request timeout in milliseconds
     * @param fallback     handler of unknown keys, or null
     */
    public ZabbixKeyDispatcher(ZabbixKeyRegistry registry, String prefix, Executor connExecutor,
                               ExecutorService mainExecutor, long timeout, Fallback fallback) {
        this.registry = registry;
        this.prefix = prefix;
        this.connExecutor = connExecutor;
        this.mainExecutor = mainExecutor;
        this.timeout = timeout;
        this.fallback = fallback;
    }

    /**
     * Answers a request through the callback: the result; {@code null} when the request prefix rejects it; an
     * error, a {@link ZabbixKeyException} when the request is wrong.
     */
    public void dispatch(String request, ZorkaCallback cb) {
        ZabbixKeyQuery q;
        try {
            q = ZabbixKeyQuery.parse(request, prefix);
        } catch (ZabbixKeyException e) {
            // A syntax error is the BSH translator's business too, until it is removed.
            if (fallback != null) {
                fallback.exec(request, cb);
            } else {
                cb.handleError(e);
            }
            return;
        }

        if (q == null) {
            cb.handleResult(null);
            return;
        }

        ZabbixKeyInfo key = registry.lookup(q.name());
        if (key == null) {
            if (fallback != null) {
                fallback.exec(request, cb);
            } else {
                cb.handleError(new ZabbixKeyException("unknown key"));
            }
            return;
        }

        Extension ext = key.extension();
        if (ext != null && ext.isTripped()) {
            cb.handleError(new ZabbixKeyException("extension " + ext.id() + " tripped"));
            return;
        }

        Object[] args;
        try {
            args = ZabbixKeyArgs.convert(key, q.args());
        } catch (ZabbixKeyException e) {
            cb.handleError(e);
            return;
        }

        try {
            connExecutor.execute(new ZabbixKeyWorker(mainExecutor, timeout, key, args, request, cb));
        } catch (RejectedExecutionException e) {
            cb.handleError(e);
        }
    }

    /**
     * @return true if the request is not rejected by the prefix (a request with bad syntax: only if there is a
     * fallback to take it)
     */
    public boolean accepts(String request) {
        try {
            return ZabbixKeyQuery.parse(request, prefix) != null;
        } catch (ZabbixKeyException e) {
            return fallback != null;
        }
    }
}
