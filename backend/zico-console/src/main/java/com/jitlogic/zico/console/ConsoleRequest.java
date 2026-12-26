package com.jitlogic.zico.console;

import java.util.List;
import java.util.Map;

/**
 * A request to the {@link Console}, as the adapter around it read it.
 *
 * @param method      the request method, in upper case
 * @param path        below the mount, decoded, {@code ""} for the start page
 * @param query       the query parameters, decoded
 * @param ifNoneMatch the header of that name, or null; only static files use it
 * @param page        what the application adds to a full page; null counts as a {@link Page} without any part
 */
public record ConsoleRequest(String method, String path, Map<String, List<String>> query, String ifNoneMatch,
                             Page page) {

    public ConsoleRequest {
        page = page != null ? page : new Page(null, null, null, null);
    }

    /**
     * What the application around the console adds to a full page; every part may be null. Fragments do not use it.
     *
     * @param user     the signed-in user; without one there is no user menu
     * @param sessions Agent Sessions named in the Store's status line; null leaves them out
     * @param headHtml HTML for the page's {@code <head>}, printed as it is, before the console's own links and scripts
     * @param notice   one line of text under the header
     */
    public record Page(User user, Integer sessions, String headHtml, String notice) {
    }

    /** The user menu: display name, {@code USER} or {@code ADMIN}, and the CSRF field of the sign-out form. */
    public record User(String name, String role, String csrfName, String csrfToken) {
    }
}
