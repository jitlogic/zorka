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

package com.jitlogic.zorka.core.mod;

import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.common.util.StringMatcher;
import com.jitlogic.zorka.core.AgentConfig;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Read-only {@link ModuleConfig} over the live {@link AgentConfig}: every getter reads the configuration at call
 * time with the semantics of the matching {@code *Cfg} method.
 */
public class AgentConfigView implements ModuleConfig {

    private static final Logger log = LoggerFactory.getLogger(AgentConfigView.class);

    private final AgentConfig config;

    /** Obsolete keys warned about so far: once per key for the lifetime of this view (one per registry). */
    private final Set<String> warnedObsolete = new HashSet<String>();

    public AgentConfigView(AgentConfig config) {
        this.config = config;
    }

    @Override
    public void obsolete(String key, String hint) {
        if (config.get(key) == null) {
            return;
        }
        synchronized (warnedObsolete) {
            if (!warnedObsolete.add(key)) {
                return;
            }
        }
        log.warn("Configuration key '" + config.nameOf(key) + "' is obsolete and ignored: " + hint);
    }

    @Override
    public boolean has(String key) {
        return config.hasCfg(key);
    }

    @Override
    public String string(String key, String def) {
        return config.stringCfg(key, def);
    }

    @Override
    public boolean bool(String key, boolean def) {
        return config.boolCfg(key, def);
    }

    @Override
    public int intValue(String key, int def) {
        return config.intCfg(key, def);
    }

    @Override
    public long longValue(String key, long def) {
        return config.longCfg(key, def);
    }

    @Override
    public long kilo(String key, long def) {
        return config.kiloCfg(key, def);
    }

    @Override
    public List<String> list(String key, String... def) {
        return config.listCfg(key, def);
    }

    @Override
    public Set<String> set(String key) {
        return new HashSet<String>(config.listCfg(key));
    }

    @Override
    public Map<String, String> map(String prefix) {
        return config.mapCfg(prefix, Collections.<String, String>emptyMap());
    }

    @Override
    public Predicate<String> matcher(String includesKey, String excludesKey) {
        final StringMatcher matcher = new StringMatcher(config.listCfg(includesKey), config.listCfg(excludesKey));
        return new Predicate<String>() {
            @Override
            public boolean test(String s) {
                return matcher.matches(s);
            }
        };
    }
}
