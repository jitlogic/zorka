package com.jitlogic.zorka.core.ext;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The catalog of an {@link Extension} as the Module Registry sees it. The entries of the Extension's own catalog are
 * read once, when the Extension loads; each {@link #entries()} call (one per registry build) keeps only those whose
 * id starts with {@code <extId>/} and is not a built-in Module id, and logs and counts the others.
 */
public final class ExtensionCatalog implements ModuleCatalog {

    private static final Logger log = LoggerFactory.getLogger(ExtensionCatalog.class);

    private final Extension extension;
    private final List<Entry> entries;
    private final Supplier<Set<String>> builtinIds;
    private final Map<String, String> aliases;

    /**
     * Reads the entries of the Extension's catalog.
     *
     * @param builtinIds ids of built-in Modules (read at each {@link #entries()} call)
     * @throws RuntimeException what {@code delegate.entries()} threw, or when it returned null
     */
    ExtensionCatalog(Extension extension, ModuleCatalog delegate, Supplier<Set<String>> builtinIds) {
        this.extension = extension;
        this.builtinIds = builtinIds;
        List<Entry> lst = delegate.entries();
        if (lst == null) {
            throw new IllegalStateException("entries() returned null");
        }
        this.entries = Collections.unmodifiableList(new ArrayList<Entry>(lst));
        Map<String, String> declared = delegate.aliases();
        this.aliases = declared != null
                ? Collections.unmodifiableMap(new LinkedHashMap<String, String>(declared))
                : Collections.<String, String>emptyMap();
    }

    /** @return the Extension owning the entries */
    public Extension extension() {
        return extension;
    }

    /** @return the entries in the Extension's namespace that do not shadow built-in Modules */
    @Override
    public List<Entry> entries() {
        String prefix = extension.id() + "/";
        Set<String> builtin = builtinIds.get();
        List<Entry> rslt = new ArrayList<Entry>(entries.size());
        for (Entry e : entries) {
            if (e == null) {
                refuse("null entry");
            } else if (!e.id().startsWith(prefix)) {
                refuse("Module id '" + e.id() + "' does not start with '" + prefix + "'");
            } else if (builtin.contains(e.id())) {
                refuse("Module id '" + e.id() + "' is a built-in Module");
            } else {
                rslt.add(e);
            }
        }
        return rslt;
    }

    /** @return the aliases of the Extension whose old and new id are both in its namespace */
    @Override
    public Map<String, String> aliases() {
        String prefix = extension.id() + "/";
        Map<String, String> rslt = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> a : aliases.entrySet()) {
            if (a.getKey() == null || a.getValue() == null
                    || !a.getKey().startsWith(prefix) || !a.getValue().startsWith(prefix)) {
                refuse("alias '" + a.getKey() + "' -> '" + a.getValue() + "' is not in '" + prefix + "'");
            } else {
                rslt.put(a.getKey(), a.getValue());
            }
        }
        return Collections.unmodifiableMap(rslt);
    }

    private void refuse(String why) {
        log.error("Extension {}: catalog entry refused: {}", extension.id(), why);
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
        extension.configError();
    }

    @Override
    public String toString() {
        return "catalog of extension " + extension.id();
    }
}
