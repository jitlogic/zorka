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
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The application's side of the services {@code spans} and {@code span-control}, as {@link AppSide} is that of the
 * others: loaded by a class loader with parent null, reached through {@link BiFunction}. The names are written out, as
 * an Adapter that was built earlier has them.
 */
public final class SpansSide implements BiFunction<String, Object, Object> {

    /** A class of the application, as its links and exceptions are. */
    private static final class Handle extends Error {
        Handle(String name) {
            super(name);
        }

        @Override
        public String toString() {
            return getMessage();
        }
    }

    private final Method provide;
    private final Method find;
    private final List<Object> received = new ArrayList<Object>();
    private volatile String state = "ACTIVE";
    private volatile boolean failing;
    private volatile boolean noSpan;

    /** @param bridge the class {@code Bridge}, null to look it up in the bootstrap loader */
    public SpansSide(Class<?> bridge) throws Exception {
        Class<?> c = bridge != null ? bridge : Class.forName("com.jitlogic.zorka.embedded.Bridge", true, null);
        provide = c.getMethod("provide", String.class, Object.class);
        find = c.getMethod("find", String.class);
    }

    /**
     * <ul>
     * <li>{@code provide}: offers all operations and the state under the name, gives the {@code Runnable}</li>
     * <li>{@code state}: the state for the next {@code provide}</li>
     * <li>{@code failing}: whether each operation throws an {@code Error} from now on</li>
     * <li>{@code no span}: whether {@code begin} gives null from now on</li>
     * <li>{@code received}: gives the calls: a list with the name of the operation and its arguments for each</li>
     * <li>{@code ids}: calls {@code ids} with both elements of the {@code String[]}</li>
     * <li>{@code spanGroups}: calls it and gives its answer</li>
     * </ul>
     */
    @Override
    @SuppressWarnings("unchecked")
    public Object apply(String operation, Object argument) {
        try {
            switch (operation) {
                case "provide":
                    return provide.invoke(null, argument, service());
                case "state":
                    state = (String) argument;
                    return null;
                case "failing":
                    failing = (Boolean) argument;
                    return null;
                case "no span":
                    noSpan = (Boolean) argument;
                    return null;
                case "received":
                    return received;
                case "ids":
                    String[] ids = (String[]) argument;
                    ((BiConsumer<String, String>) control("ids")).accept(ids[0], ids[1]);
                    return null;
                case "spanGroups":
                    return ((Supplier<Object>) control("spanGroups")).get();
                default:
                    throw new IllegalArgumentException(operation);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private Object control(String operation) throws ReflectiveOperationException {
        return ((Map<?, ?>) find.invoke(null, "span-control")).get(operation);
    }

    private Map<String, Object> service() {
        Function<Object[], Object[]> begin = this::begin;
        BiFunction<Object, Object, Object> enter = (link, captured) -> {
            called("enter", link, captured);
            return new Handle("scope");
        };
        Consumer<Object> leave = scope -> called("leave", scope);
        Supplier<Object> capture = () -> {
            called("capture");
            return new Handle("captured");
        };
        BiConsumer<Object, BiConsumer<String, String>> inject = (link, header) -> {
            called("inject", link);
            header.accept("traceparent", "of " + link);
        };
        Consumer<Object[]> end = row -> called("end", row);
        Consumer<Object> drop = link -> called("drop", link);

        Map<String, Object> service = new HashMap<String, Object>();
        service.put("state", state);
        service.put("begin", begin);
        service.put("enter", enter);
        service.put("leave", leave);
        service.put("capture", capture);
        service.put("inject", inject);
        service.put("end", end);
        service.put("drop", drop);
        return service;
    }

    @SuppressWarnings("unchecked")
    private Object[] begin(Object[] row) {
        called("begin", row);
        if (row[4] != null) {
            received.add(((Function<String, String>) row[4]).apply("traceparent"));
        }
        return noSpan ? null : new Object[] {new Handle("link"), "trace id", "parent id", "span id"};
    }

    private void called(String operation, Object... arguments) {
        List<Object> call = new ArrayList<Object>();
        call.add(operation);
        call.addAll(Arrays.asList(arguments));
        received.add(call);
        if (failing) {
            throw new Handle("failure of " + operation);
        }
    }
}
