package org.glassfish.jersey.server;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;

import java.util.List;

/** Test stub under Jersey's name; the list may be replaced by a hostile value. */
public class ExtendedUriInfo {

    private final Object templates;
    private final boolean fail;

    /** @param templates the {@code getMatchedTemplates()} result: usually a {@code List<UriTemplate>} */
    public ExtendedUriInfo(Object templates, boolean fail) {
        this.templates = templates;
        this.fail = fail;
    }

    public Object getMatchedTemplates() {
        if (fail) {
            throw new InjectedFault("ExtendedUriInfo.getMatchedTemplates");
        }
        return templates;
    }
}
