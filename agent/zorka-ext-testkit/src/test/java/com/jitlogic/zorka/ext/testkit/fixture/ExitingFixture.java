package com.jitlogic.zorka.ext.testkit.fixture;

/** Fixture class that breaks the Policy Check ({@code System.exit}); never loaded. */
public class ExitingFixture {

    public void exit() {
        System.exit(1);
    }
}
