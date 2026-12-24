package org.quartz.spi;

import org.quartz.Trigger;

/** Quartz fake: the hook of {@code QUARTZ_MISFIRE}. */
public interface SchedulerSignaler {

    void notifyTriggerListenersMisfired(Trigger trigger);
}
