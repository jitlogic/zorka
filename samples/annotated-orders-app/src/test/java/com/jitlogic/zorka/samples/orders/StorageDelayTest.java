package com.jitlogic.zorka.samples.orders;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code orders.storage-delay}: storing and finding an order take the time that a database would. */
class StorageDelayTest {

    private final OrderService orders = new OrderService(new InventoryService(), new PaymentService(), 20);

    @Test
    void storingAndFindingAnOrderWaitOnceEach() {
        Order order = new Order("s1", Channel.WEB, new Customer("c1", "gold"),
                List.of(new OrderItem("BOOK", 1, BigDecimal.TEN)));

        long start = System.nanoTime();
        orders.place(order);
        long placed = System.nanoTime();
        orders.find("s1");
        long found = System.nanoTime();

        assertTrue(placed - start >= 20_000_000, "place: " + (placed - start) + " ns");
        assertTrue(found - placed >= 20_000_000, "find: " + (found - placed) + " ns");
    }
}
