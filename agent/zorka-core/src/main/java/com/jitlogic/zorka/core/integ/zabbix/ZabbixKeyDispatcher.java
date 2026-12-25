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
 * run the key method. A request for an unknown key or with bad syntax is answered with a {@link ZabbixKeyException}.
 * It sees the registry only: a request never creates a Module.
 */
public class ZabbixKeyDispatcher {

    private final ZabbixKeyRegistry registry;
    private final String prefix;
    private final Executor connExecutor;
    private final ExecutorService mainExecutor;
    private final long timeout;

    /**
     * @param registry     keys
     * @param prefix       {@code zorka.prefix} or null
     * @param connExecutor runs workers (they wait for results)
     * @param mainExecutor runs key methods
     * @param timeout      request timeout in milliseconds
     */
    public ZabbixKeyDispatcher(ZabbixKeyRegistry registry, String prefix, Executor connExecutor,
                               ExecutorService mainExecutor, long timeout) {
        this.registry = registry;
        this.prefix = prefix;
        this.connExecutor = connExecutor;
        this.mainExecutor = mainExecutor;
        this.timeout = timeout;
    }

    /** @return request timeout in milliseconds */
    public long getTimeout() {
        return timeout;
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
            cb.handleError(e);
            return;
        }

        if (q == null) {
            cb.handleResult(null);
            return;
        }

        ZabbixKeyInfo key = registry.lookup(q.name());
        if (key == null) {
            cb.handleError(new ZabbixKeyException("unknown key"));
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
     * @return false only when the request prefix rejects the request; a request with bad syntax is accepted,
     * so that it is answered with a {@link ZabbixKeyException}
     */
    public boolean accepts(String request) {
        try {
            return ZabbixKeyQuery.parse(request, prefix) != null;
        } catch (ZabbixKeyException e) {
            return true;
        }
    }
}
