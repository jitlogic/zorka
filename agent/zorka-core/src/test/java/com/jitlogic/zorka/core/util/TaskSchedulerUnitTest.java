package com.jitlogic.zorka.core.util;

import com.jitlogic.zorka.common.util.JmxObject;
import org.junit.Test;

import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * The scheduler thread runs collector cycles and scheduled tasks with no context class loader, so that libraries whose
 * objects are read there fall back to their own loader (Spring Boot resolves {@code classpath:} locations of an SSL
 * bundle that way) instead of the system loader, which cannot see the classes of a fat jar.
 */
public class TaskSchedulerUnitTest {

    @Test(timeout = 10000)
    public void aTaskHasNoContextClassLoaderWhoeverSchedulesIt() throws Exception {
        final CompletableFuture<ClassLoader> seen = new CompletableFuture<ClassLoader>();
        ClassLoader cl0 = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(new URLClassLoader(new URL[0]));
        try {
            // a new scheduler: its thread is started here, by a thread with a loader of its own
            ScheduledFuture<?> task = new TaskScheduler() { }.schedule(
                () -> seen.complete(Thread.currentThread().getContextClassLoader()), 60000, 0);
            try {
                assertNull(seen.get(5, TimeUnit.SECONDS));
            } finally {
                task.cancel(false);
            }
        } finally {
            Thread.currentThread().setContextClassLoader(cl0);
        }
    }

    /** Reading a JMX attribute of an MBean server with a loader of its own leaves a thread without a loader as it was. */
    @Test
    public void aJmxObjectGivesAThreadWithoutLoaderItsNullLoaderBack() throws Exception {
        JmxObject runtime = new JmxObject(new ObjectName("java.lang:type=Runtime"),
            ManagementFactory.getPlatformMBeanServer(), new URLClassLoader(new URL[0]));
        ClassLoader cl0 = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(null);
        try {
            assertNotNull(runtime.get("Name"));
            assertNull(Thread.currentThread().getContextClassLoader());
        } finally {
            Thread.currentThread().setContextClassLoader(cl0);
        }
    }
}
