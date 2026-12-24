package com.jitlogic.zorka.instrument.annotations;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/** The check of text templates at class loading: {@code expr}, {@code @Trace.value}, {@code @Failure.type}. */
public class TemplateNamesUnitTest {

    private static final Set<String> KNOWN = set("arg1", "order", "self", "result");

    private static Set<String> set(String... names) {
        return new HashSet<String>(Arrays.asList(names));
    }

    private static Set<String> names(String template) {
        return Expression.templateNames(template, KNOWN);
    }

    private static void rejected(String template, String message) {
        try {
            names(template);
            fail("accepted: " + template);
        } catch (IllegalArgumentException e) {
            assertEquals(message, e.getMessage());
        }
    }

    @Test
    public void namesOfAllOperandsAlternativesIncluded() {
        assertEquals(set("order", "self", "result"), names("${order.id}-${self|result:none} of ${order}"));
        assertEquals(set("arg1"), names("$${arg1~3}}"));
    }

    @Test
    public void textWithoutOperandsUsesNoName() {
        for (String text : new String[]{"", "place-order", "$", "$x", "{order}", "}", "cost $ {order}", "$}{"}) {
            assertEquals(text, set(), names(text));
        }
    }

    @Test(expected = UnsupportedOperationException.class)
    public void namesCannotBeChanged() {
        names("${order}").add("self");
    }

    @Test
    public void errorsNameTheProblemAndItsColumnInTheWholeText() {
        rejected("id ${ordr.id}", "unknown name 'ordr' at 6 in \"id ${ordr.id}\" (known: arg1, order, result, self)");
        rejected("${order} ${ self }",
            "unknown name ' self ' at 12 in \"${order} ${ self }\" (known: arg1, order, result, self)");
        rejected("${order~abc}", "'~' needs a length of 0 or more, not 'abc' at 9 in \"${order~abc}\"");
        rejected("${order} ${self", "unclosed ${ at 10 in \"${order} ${self\"");
        rejected("${", "unclosed ${ at 1 in \"${\"");
    }
}
