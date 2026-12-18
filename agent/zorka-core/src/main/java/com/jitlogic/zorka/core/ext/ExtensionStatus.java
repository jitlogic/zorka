package com.jitlogic.zorka.core.ext;

/** State of an {@link Extension}. */
public enum ExtensionStatus {

    /** Catalog loaded; its Modules can be created. */
    LOADED,
    /** Not loaded (no class loader created): jar missing, duplicated, malformed, incompatible or failing the Policy Check. */
    REFUSED,
    /** Exceeded {@code ext.error.limit}: processors are no-ops, keys unsupported, Modules stopped until reload. */
    TRIPPED,
    /** Catalog could not be loaded, or the id is no longer listed in {@code extensions}. */
    DISABLED;

    /** @return the name used in diagnostics, e.g. {@code loaded} */
    public String text() {
        return name().toLowerCase();
    }
}
