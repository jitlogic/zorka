package com.jitlogic.zorka.instrument.messaging;

import org.junit.Test;

import java.util.ArrayList;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MessagingTypesUnitTest {

    @Test
    public void aClassItsSuperclassesAndTheirInterfacesMatchByName() {
        Object l = new ArrayList<String>();
        assertTrue(MessagingTypes.isA(l, "java.util.ArrayList"));
        assertTrue(MessagingTypes.isA(l, "java.util.AbstractList"));
        assertTrue("an interface of an interface", MessagingTypes.isA(l, "java.util.Collection"));
        assertTrue("an interface of a superclass", MessagingTypes.isA(l, "java.lang.Iterable"));
    }

    @Test
    public void otherNamesAndNullDoNotMatch() {
        assertFalse(MessagingTypes.isA(new ArrayList<String>(), "java.util.Map"));
        assertFalse(MessagingTypes.isA(null, "java.lang.Object"));
    }
}
