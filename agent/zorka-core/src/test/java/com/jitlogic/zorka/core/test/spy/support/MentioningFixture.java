package com.jitlogic.zorka.core.test.spy.support;

import com.jitlogic.zorka.core.test.spy.support.ann.Level;

/** Uses a type of package {@code ann} but has none of its annotations. */
public class MentioningFixture {

    public Level level = Level.LOW;

    public Level level() {
        return level;
    }
}
