/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package org.springframework.boot;

import org.springframework.context.ConfigurableApplicationContext;

import java.util.concurrent.Callable;

/**
 * Fake of Boot's application: one instance {@code run(String...)} and a static overload that delegates to it. The
 * test gives what the run does.
 */
public class SpringApplication {

    /** The deliberate abandon of a run by a hook of Boot's tooling. */
    public static class AbandonedRunException extends RuntimeException {
    }

    private final Object mainApplicationClass;
    private final Callable<?> body;

    /**
     * @param mainApplicationClass what {@link #getMainApplicationClass()} returns; a RuntimeException is thrown
     * @param body                 the run, which returns the context
     */
    public SpringApplication(Object mainApplicationClass, Callable<?> body) {
        this.mainApplicationClass = mainApplicationClass;
        this.body = body;
    }

    public ConfigurableApplicationContext run(String... args) {
        try {
            return (ConfigurableApplicationContext) body.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static ConfigurableApplicationContext run(Class<?> primarySource, String... args) {
        ConfigurableApplicationContext context = () -> true;
        return new SpringApplication(primarySource, () -> context).run(args);
    }

    /** Boot's returns a {@code Class}; {@code Object} here, so that a test can give something else. */
    public Object getMainApplicationClass() {
        if (mainApplicationClass instanceof RuntimeException) {
            throw (RuntimeException) mainApplicationClass;
        }
        return mainApplicationClass;
    }
}
