package com.jitlogic.zico.console;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/** What a Content Security Policy without {@code 'unsafe-inline'} would block in a page; for the tests of both consoles. */
public final class InlineCode {

    private InlineCode() {
    }

    /** Inline styles and scripts, {@code on…} attributes and {@code javascript:} URLs, in order of appearance. */
    public static List<String> in(Document page) {
        List<String> found = new ArrayList<>();
        for (Element element : page.getAllElements()) {
            String tag = element.normalName();
            if (tag.equals("style")) {
                found.add("<style>");
            }
            if (tag.equals("script") && (!element.hasAttr("src") || !element.data().isBlank())) {
                found.add("inline <script>");
            }
            for (Attribute attribute : element.attributes()) {
                String name = attribute.getKey().toLowerCase(Locale.ROOT);
                String value = attribute.getValue().strip().toLowerCase(Locale.ROOT);
                if (name.equals("style") || name.startsWith("on") || value.startsWith("javascript:")) {
                    found.add("<" + tag + " " + attribute.html() + ">");
                }
            }
        }
        return found;
    }
}
