package org.apache.logging.log4j;

import org.apache.logging.log4j.spi.StandardLevel;

/** Fake of Log4j2's level: a custom level has the standard level of its band. */
public class Level {
    private final String name;
    private final StandardLevel standardLevel;

    private Level(String name, StandardLevel standardLevel) {
        this.name = name;
        this.standardLevel = standardLevel;
    }

    public static Level forName(String name, StandardLevel band) {
        return new Level(name, band);
    }

    public StandardLevel getStandardLevel() {
        return standardLevel;
    }

    @Override
    public String toString() {
        return name;
    }
}
