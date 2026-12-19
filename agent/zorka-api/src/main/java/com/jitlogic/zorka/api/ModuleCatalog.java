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

package com.jitlogic.zorka.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * List of the Modules an agent or an Extension provides. The agent takes a list of catalogs: its own first, then
 * those of Extensions.
 *
 * <p>An {@link Entry} names a Module, says which Module Triggers start it and holds the lambda that creates it.
 * A catalog never loads Module classes: factories are lambdas {@code ctx -> new X(ctx)} and {@code className}
 * is the name of {@code X}, so the Module Registry can resolve
 * {@link ModuleContext#require(Class) require(Class)} before {@code X} is loaded.</p>
 */
public interface ModuleCatalog {

    /** @return the entries, in catalog order. */
    List<Entry> entries();

    /**
     * Module ids that used to exist and now mean another Module: old id to new id. The catalog that owns the new Module
     * declares them. Where the configuration names a Module ({@code modules}, {@code auto.<prefix>}), the agent creates
     * the new Module for an old id and logs one warning. The agent ignores, as a configuration error, an alias whose
     * old id is a Module id or already an alias (the first catalog wins) or is malformed, and one whose new id is not
     * a Module id (so aliases do not chain).
     *
     * @return the aliases, unmodifiable; empty by default.
     */
    default Map<String, String> aliases() {
        return Collections.emptyMap();
    }

    /**
     * @param oldId id that used to exist
     * @param newId id of the Module that replaces it
     * @return a catalog with the same entries and aliases plus this one; an alias for an old id this catalog already
     *         has is ignored (the first one wins)
     * @throws IllegalArgumentException when an id is null
     */
    default ModuleCatalog withAlias(String oldId, String newId) {
        if (oldId == null || newId == null) {
            throw new IllegalArgumentException("alias id is null");
        }
        Map<String, String> merged = new LinkedHashMap<String, String>(aliases());
        if (!merged.containsKey(oldId)) {
            merged.put(oldId, newId);
        }
        return new ListModuleCatalog(entries(), Collections.unmodifiableMap(merged));
    }

    /**
     * @param entries entries of the catalog
     * @return a catalog of the given entries, in the given order; the list of its entries is unmodifiable
     * @throws IllegalArgumentException when the entries or any of them is null
     */
    static ModuleCatalog of(Entry... entries) {
        if (entries == null) {
            throw new IllegalArgumentException("entries are null");
        }
        for (Entry e : entries) {
            if (e == null) {
                throw new IllegalArgumentException("catalog entry is null");
            }
        }
        final List<Entry> list = Collections.unmodifiableList(new ArrayList<Entry>(Arrays.asList(entries)));
        return new ListModuleCatalog(list, Collections.<String, String>emptyMap());
    }

    /**
     * Creates an entry.
     *
     * @param id        Module id: lower case words separated by {@code . / _ -} (for example {@code jdbc/pgsql},
     *                  {@code libs/spring5}, {@code init})
     * @param className name of the Module class, as {@code Class.getName()} gives it
     * @param factory   creates the Module, a lambda {@code ctx -> new X(ctx)}
     * @param triggers  Module Trigger prefixes: class name prefixes whose first load starts this Module
     * @return the entry
     * @throws IllegalArgumentException when the id is malformed, or {@code className}, {@code factory} or
     *                                  {@code triggers} (or one of its elements) is null
     */
    static Entry entry(String id, String className, ModuleFactory factory, String... triggers) {
        if (id == null || !Entry.ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid module id: " + id);
        }
        if (className == null) {
            throw new IllegalArgumentException("Module " + id + ": className is null");
        }
        if (factory == null) {
            throw new IllegalArgumentException("Module " + id + ": factory is null");
        }
        if (triggers == null) {
            throw new IllegalArgumentException("Module " + id + ": triggers are null");
        }
        for (String t : triggers) {
            if (t == null) {
                throw new IllegalArgumentException("Module " + id + ": trigger is null");
            }
        }
        return new Entry(id, className, factory, triggers);
    }

    /** One Module of a catalog. */
    final class Entry {

        static final Pattern ID = Pattern.compile("[a-z0-9]+([./_-][a-z0-9]+)*");

        private final String id;
        private final String className;
        private final ModuleFactory factory;
        private final List<String> triggers;

        Entry(String id, String className, ModuleFactory factory, String[] triggers) {
            this.id = id;
            this.className = className;
            this.factory = factory;
            this.triggers = Collections.unmodifiableList(new ArrayList<String>(Arrays.asList(triggers)));
        }

        /** @return Module id. */
        public String id() {
            return id;
        }

        /** @return name of the Module class. */
        public String className() {
            return className;
        }

        /** @return the factory that creates the Module. */
        public ModuleFactory factory() {
            return factory;
        }

        /** @return Module Trigger prefixes; unmodifiable. */
        public List<String> triggers() {
            return triggers;
        }

        /** @return the Module id. */
        @Override
        public String toString() {
            return id;
        }
    }
}
