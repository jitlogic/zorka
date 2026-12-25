package com.jitlogic.zorka.samples.orders;

import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Counter;
import com.jitlogic.zorka.annotations.Failure;
import com.jitlogic.zorka.annotations.Outcome;
import com.jitlogic.zorka.annotations.Target;
import com.jitlogic.zorka.annotations.Timed;
import com.jitlogic.zorka.annotations.Trace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class OrderService {

    private final Map<String, Receipt> receipts = new ConcurrentHashMap<>();
    private final InventoryService inventory;
    private final PaymentService payments;
    private final long storageDelay;

    /** @param storageDelay milliseconds that storing or finding an order takes, as a database would; 0 for none */
    public OrderService(InventoryService inventory, PaymentService payments,
                        @Value("${orders.storage-delay}") long storageDelay) {
        this.inventory = inventory;
        this.payments = payments;
        this.storageDelay = storageDelay;
    }

    /** A span of its own, a duration metric by channel, and two counters. A rejected order counts as a failure. */
    @Trace("place-order")
    @Timed("app.order.place.duration")
    @Counter(value = "app.order.large", when = "${order.total} > 1000")
    @Counter(value = "app.order.items", add = "${order.items.size()}", unit = "{item}", on = Outcome.SUCCESS)
    @Failure(when = "${result.status} == 'REJECTED'", type = "rejected")
    @Attr(value = "order.status", expr = "${result.status}")
    public Receipt place(
            @Attr(value = "order.id", expr = "${arg.id}", to = {Target.TRACE, Target.SPAN})
            @Attr(value = "order.channel", expr = "${arg.channel}", to = {Target.TRACE, Target.METRICS})
            @Attr(value = "order.customer", expr = "${arg.customer.id} (${arg.customer.tier:standard})")
            Order order) {
        Receipt receipt = process(order);
        waitForStorage();
        receipts.put(order.id(), receipt);
        return receipt;
    }

    /** No span: the method shows up in the call tree of the HTTP request. A missing order is not an error. */
    @Timed("app.order.find.duration")
    @Failure(ignore = OrderNotFoundException.class)
    public Receipt find(@Attr(value = "order.id", to = Target.SPAN) String id) {
        waitForStorage();
        Receipt receipt = receipts.get(id);
        if (receipt == null) {
            throw new OrderNotFoundException(id);
        }
        return receipt;
    }

    public int count() {
        return receipts.size();
    }

    private void waitForStorage() {
        if (storageDelay > 0) {
            try {
                Thread.sleep(storageDelay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private Receipt process(Order order) {
        if (!inventory.reserve(order.items())) {
            return Receipt.rejected(order.id(), "out of stock");
        }
        if (!payments.charge(order.customer(), order.total())) {
            inventory.release(order.items());
            return Receipt.rejected(order.id(), "payment declined");
        }
        return Receipt.accepted(order.id());
    }
}
