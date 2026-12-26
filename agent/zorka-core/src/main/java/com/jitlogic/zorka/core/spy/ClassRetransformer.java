/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.spy;

import org.slf4j.Logger;
import org.slf4j.event.Level;

import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;

/**
 * Selects loaded classes and retransforms them in blocks, on the calling thread. Logs with the logger of its user.
 */
public class ClassRetransformer {

    private final Instrumentation instrumentation;

    private final Logger log;

    /**
     * @param instrumentation null when classes cannot be retransformed; then only the construction is allowed
     * @param log             logger of the user
     */
    public ClassRetransformer(Instrumentation instrumentation, Logger log) {
        this.instrumentation = instrumentation;
        this.log = log;
    }

    /**
     * @return true when the class is no interface and the JVM can change it
     */
    public boolean canRetransform(Class<?> clazz) {
        return !clazz.isInterface() && instrumentation.isModifiableClass(clazz);
    }

    /**
     * Selects loaded classes by matchers.
     *
     * @param oldSet       matchers until now; may be null
     * @param newSet       matchers from now on
     * @param isSdef       true: classes that match either set; false: classes that match only one of them
     * @param matchMethods passed to the matchers
     * @return classes the JVM can change, in its order
     */
    public List<Class<?>> select(SpyMatcherSet oldSet, SpyMatcherSet newSet, boolean isSdef, boolean matchMethods) {
        List<Class<?>> classes = new ArrayList<Class<?>>();
        for (Class<?> clazz : instrumentation.getAllLoadedClasses()) {
            if (clazz.isInterface()) {
                continue;
            }
            // Always both sets: classMatch() of the tracer's matchers also loads the .ztx files of the class.
            boolean oldMatch = oldSet != null && oldSet.classMatch(clazz, matchMethods);
            boolean newMatch = newSet.classMatch(clazz, matchMethods);
            if ((isSdef ? (oldMatch || newMatch) : (oldMatch != newMatch)) && canRetransform(clazz)) {
                classes.add(clazz);
            }
        }
        return classes;
    }

    /**
     * Retransforms the classes in their order. A class the JVM refuses is logged and left out; the others of its block
     * are retransformed.
     *
     * @param classes   not kept
     * @param blockSize classes per call of the JVM, at least 1
     * @param waitMs    wait after each block of which a class was retransformed; 0: none
     * @param level     level of the message about a class left out: ERROR, otherwise DEBUG
     * @return number of classes left out
     */
    public int retransform(List<Class<?>> classes, int blockSize, long waitMs, Level level) {
        int leftOut = 0;
        for (int from = 0; from < classes.size(); from += blockSize) {
            List<Class<?>> block = classes.subList(from, Math.min(from + blockSize, classes.size()));
            if (log.isTraceEnabled()) {
                for (Class<?> c : block) {
                    log.trace("Retransforming class: " + c.getName());
                }
            }
            int refused = retransformBlock(block, level);
            leftOut += refused;
            // Outside the attempt that is halved: an interrupt must not retransform a finished block again.
            if (waitMs > 0 && refused < block.size()) {
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException e) {
                    logFailure(block.get(block.size() - 1), e, level);
                }
            }
        }
        return leftOut;
    }

    /** A failed call has changed no class (the JVM promises it), so both halves of the block can be tried. */
    private int retransformBlock(List<Class<?>> block, Level level) {
        try {
            instrumentation.retransformClasses(block.toArray(new Class<?>[0]));
            return 0;
        } catch (Throwable e) {
            if (block.size() == 1) {
                logFailure(block.get(0), e, level);
                return 1;
            }
        }
        int half = block.size() / 2;
        return retransformBlock(block.subList(0, half), level)
            + retransformBlock(block.subList(half, block.size()), level);
    }

    private void logFailure(Class<?> clazz, Throwable e, Level level) {
        String msg = "Error when trying to retransform class:" + clazz.getName();
        if (level == Level.ERROR) {
            log.error(msg, e);
        } else {
            log.debug(msg, e);
        }
    }
}
