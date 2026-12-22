package com.example.webflux;

import com.example.http.Ext;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebExchangeDecorator;
import reactor.core.scheduler.TestSchedulers;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** What a handler does, by the exchange attribute {@code test.action}. */
public final class Actions {

    /** A mutated exchange ({@code exchange.mutate()}). */
    static final class Mutated extends ServerWebExchangeDecorator {
        Mutated(ServerWebExchange delegate) {
            super(delegate);
        }
    }

    private Actions() {
    }

    static Object run(ServerWebExchange exchange, Map<String, Object> result) {
        String action = String.valueOf(exchange.getAttributes().get("test.action"));
        result.put("handlerThread", Thread.currentThread().getName());
        if (action.startsWith("downstream:")) {
            throw new DownstreamException(Integer.parseInt(action.substring(11)));
        }
        if (action.startsWith("status:")) {
            throw new StatusException(Integer.parseInt(action.substring(7)));
        }
        switch (action) {
            case "notFound":
                throw new NotFoundException();
            case "fail":
                throw new IllegalStateException("boom");
            case "hop":
                hop(result, "schedule");
                hop(result, "fromExecutor");
                hop(result, "virtual");
                return "hopped";
            case "upgrade":
                return new UpgradeStrategy().upgrade(new Mutated(exchange), null, null, null);
            case "ext":
                ext(exchange, (Ext) result.get("ext"));
                return "ext";
            default:
                return "item:" + exchange.getAttributes().get("test.id");
        }
    }

    private static void hop(Map<String, Object> result, String how) {
        ExecutorService exec = Executors.newSingleThreadExecutor(r -> new Thread(r, "parallel-" + how));
        try {
            Runnable work = () -> Work.onScheduler(result, how);
            if ("schedule".equals(how)) {
                TestSchedulers.schedule(exec, work).get();
            } else if ("virtual".equals(how)) {
                TestSchedulers.virtual(exec, work).get();
            } else {
                TestSchedulers.fromExecutor(exec, work).get();
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            exec.shutdownNow();
        }
    }

    private static void ext(ServerWebExchange exchange, final Ext ext) {
        final ServerWebExchange mutated = new Mutated(new Mutated(exchange));
        Thread t = new Thread(() -> ext.exchange(mutated, "from-another-thread"));
        t.start();
        try {
            t.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
