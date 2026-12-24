package org.quartz;

/** Quartz fake: a class that declares only this interface is a {@link Job} all the same. */
public interface InterruptableJob extends Job {

    void interrupt();
}
