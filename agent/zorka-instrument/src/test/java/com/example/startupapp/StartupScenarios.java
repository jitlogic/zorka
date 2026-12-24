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
package com.example.startupapp;

import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Map;
import java.util.concurrent.Callable;

/** The application of the {@code spring/startup} tests; reached through JDK types only. */
public final class StartupScenarios {

    private StartupScenarios() {
    }

    /** The main class of the application. */
    public static final class DemoApplication {
    }

    /** A context with an environment. */
    public static final class Context implements ConfigurableApplicationContext {

        private final Object environment;

        Context(Object environment) {
            this.environment = environment;
        }

        public Object getEnvironment() {
            return environment;
        }

        @Override
        public boolean isRunning() {
            return true;
        }
    }

    /** An environment over a map; a RuntimeException as a value is thrown. */
    public static final class Environment {

        private final Map<String, ?> properties;

        Environment(Map<String, ?> properties) {
            this.properties = properties;
        }

        public Object getProperty(String key) {
            Object value = properties.get(key);
            if (value instanceof RuntimeException) {
                throw (RuntimeException) value;
            }
            return value;
        }
    }

    public static Class<?> mainClass() {
        return DemoApplication.class;
    }

    public static Object environment(Map<String, ?> properties) {
        return new Environment(properties);
    }

    public static Object context(Object environment) {
        return new Context(environment);
    }

    public static Object application(Object mainApplicationClass, Callable<?> body) {
        return new SpringApplication(mainApplicationClass, body);
    }

    public static Object run(Object application) {
        return ((SpringApplication) application).run(new String[0]);
    }

    public static Object runStatic(Class<?> primarySource) {
        return SpringApplication.run(primarySource, new String[0]);
    }

    public static RuntimeException abandoned() {
        return new SpringApplication.AbandonedRunException();
    }
}
