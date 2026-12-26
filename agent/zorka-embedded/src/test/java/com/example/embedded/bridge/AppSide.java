/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.example.embedded.bridge;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The application's side of the Bridge, as the Spring Adapter is: knows no type of the Agent, only names and JDK types.
 * Loaded by a class loader with parent null; tests reach it through {@link BiFunction}, with an operation and its argument.
 */
public final class AppSide implements BiFunction<String, Object, Object>, Consumer<Object> {

    /** A class of the application, as its exceptions are. */
    private static final class AppError extends Error {
        AppError(String message) {
            super(message);
        }
    }

    private final Method provide;
    private final Method find;
    private final List<Object> received = new ArrayList<Object>();
    private volatile boolean failing;

    /** @param bridge the class {@code Bridge}, null to look it up in the bootstrap loader */
    public AppSide(Class<?> bridge) throws Exception {
        Class<?> c = bridge != null ? bridge : Class.forName("com.jitlogic.zorka.embedded.Bridge", true, null);
        provide = c.getMethod("provide", String.class, Object.class);
        find = c.getMethod("find", String.class);
    }

    /**
     * <ul>
     * <li>{@code provide}: offers this object under the name, gives the {@code Runnable}</li>
     * <li>{@code find}: gives the service of that name</li>
     * <li>{@code subscribe}: calls the service of that name, a {@code Function}, with this object and gives its answer</li>
     * <li>{@code failing}: whether this object throws an {@code Error} from now on, each time it is called</li>
     * <li>{@code received}: gives what this object was called with</li>
     * </ul>
     */
    @Override
    @SuppressWarnings("unchecked")
    public Object apply(String operation, Object argument) {
        try {
            switch (operation) {
                case "provide":
                    return provide.invoke(null, argument, this);
                case "find":
                    return find.invoke(null, argument);
                case "subscribe":
                    return ((Function<Object, Object>) find.invoke(null, argument)).apply(this);
                case "failing":
                    failing = (Boolean) argument;
                    return null;
                case "received":
                    return received;
                default:
                    throw new IllegalArgumentException(operation);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A call of the Agent. */
    @Override
    public void accept(Object argument) {
        received.add(argument);
        if (failing) {
            throw new AppError("call " + received.size());
        }
    }
}
