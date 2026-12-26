/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.core.spy.RealSpyRetransformer;
import com.jitlogic.zorka.core.spy.SpyMatcherSet;
import com.jitlogic.zorka.core.spy.SpyRetransformer;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The retransformer of the Embedded Agent: collects the requests until {@link LoadedClasses} has done the classes from
 * before the start, then passes every call through. One object for the life of the Agent, as several classes hold it.
 */
final class DeferredRetransformer implements SpyRetransformer {

    /** A collected request. */
    static final class Request {
        private final Runnable action;
        /** Matchers of a request by definition: until then, may be null, and from then on. Both null for another request. */
        final SpyMatcherSet oldSet, newSet;

        private Request(Runnable action, SpyMatcherSet oldSet, SpyMatcherSet newSet) {
            this.action = action;
            this.oldSet = oldSet;
            this.newSet = newSet;
        }
    }

    private final RealSpyRetransformer real;

    /**
     * Requests in their order, null once open. Changed, and its content used, under the lock of this object only. Under
     * it no lock of the transformer or the Module Registry is taken: whoever holds one of those may be waiting here.
     */
    private volatile List<Request> collected = new ArrayList<Request>();

    DeferredRetransformer(RealSpyRetransformer real) {
        this.real = real;
    }

    /** @return false when open: the caller passes its call through */
    private boolean collect(Runnable action, SpyMatcherSet oldSet, SpyMatcherSet newSet) {
        if (collected == null) {
            return false;
        }
        synchronized (this) {
            if (collected == null) {
                return false;
            }
            collected.add(new Request(action, oldSet, newSet));
            return true;
        }
    }

    /** Takes the requests by definition out, in their order. Only before {@link #open}. */
    synchronized List<Request> takeDefinitions() {
        List<Request> taken = new ArrayList<Request>();
        for (Iterator<Request> it = collected.iterator(); it.hasNext(); ) {
            Request request = it.next();
            if (request.newSet != null) {
                taken.add(request);
                it.remove();
            }
        }
        return taken;
    }

    /**
     * Ends the collecting. Each collected request becomes a background task of the real retransformer and is not carried
     * out here: its scan may load classes, and so wait for locks whose holders wait for the lock of this object.
     *
     * @param first carried out before the collected ones
     */
    synchronized void open(List<Request> first) {
        try {
            for (Request request : first) {
                real.runInBackground(request.action);
            }
            for (Request request : collected) {
                real.runInBackground(request.action);
            }
        } finally {
            collected = null;
        }
    }

    /** @return true while collecting */
    @Override
    public boolean retransform(SpyMatcherSet oldSet, SpyMatcherSet newSet, boolean isSdef) {
        return collect(() -> real.retransform(oldSet, newSet, isSdef), isSdef ? oldSet : null, isSdef ? newSet : null)
                || real.retransform(oldSet, newSet, isSdef);
    }

    /** @return true while collecting */
    @Override
    public boolean retransform(Set<String> classNames) {
        return collect(() -> real.retransform(classNames), null, null) || real.retransform(classNames);
    }

    /** The limited time begins when the request is carried out. */
    @Override
    public void retransformWhenLoaded(Set<String> names, Predicate<Class<?>> filter) {
        if (!collect(() -> real.retransformWhenLoaded(names, filter), null, null)) {
            real.retransformWhenLoaded(names, filter);
        }
    }

    @Override
    public boolean isEnabled() {
        return real.isEnabled();
    }

    @Override
    public Class[] getAllLoadedClasses() {
        return real.getAllLoadedClasses();
    }
}
