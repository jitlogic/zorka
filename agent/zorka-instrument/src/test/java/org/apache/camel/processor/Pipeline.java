package org.apache.camel.processor;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProcessor;
import org.apache.camel.Exchange;

import java.util.List;

/**
 * Fake of Camel's pipeline: runs its steps one after another, each when the one before has called back, on the thread
 * of that call; a failed exchange skips the steps left. As in Camel, {@code process} returns false always.
 */
public class Pipeline implements AsyncProcessor {

    private final List<AsyncProcessor> steps;
    private String routeId;

    public Pipeline(List<AsyncProcessor> steps) {
        this.steps = steps;
    }

    public String getRouteId() {
        if (RoutePipeline.HOSTILE_ID.equals(routeId)) {
            throw new InjectedFault("getRouteId");
        }
        return routeId;
    }

    public void setRouteId(String routeId) {
        this.routeId = routeId;
    }

    @Override
    public void process(Exchange exchange) {
        process(exchange, doneSync -> { });
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        step(0, exchange, callback);
        return false;
    }

    private void step(int i, Exchange exchange, AsyncCallback callback) {
        if (i == steps.size() || exchange.getException() != null) {
            callback.done(false);
        } else {
            steps.get(i).process(exchange, doneSync -> step(i + 1, exchange, callback));
        }
    }
}
