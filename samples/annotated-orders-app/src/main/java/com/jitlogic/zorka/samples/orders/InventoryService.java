package com.jitlogic.zorka.samples.orders;

import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.TracePoint;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** All public methods appear in the call tree. */
@Service
@TracePoint
public class InventoryService {

    private final Map<String, Integer> stock = new HashMap<>(Map.of("BOOK", 1000, "LAMP", 50, "DESK", 5));

    /** @return false when any item is out of stock; nothing is reserved then */
    @Attr("inventory.reserved")
    public synchronized boolean reserve(
            @Attr(value = "inventory.items", expr = "${arg.size()}") List<OrderItem> items) {
        Map<String, Integer> left = new HashMap<>(stock);
        for (OrderItem item : items) {
            if (left.merge(item.sku(), -item.quantity(), Integer::sum) < 0) {
                return false;
            }
        }
        stock.putAll(left);
        return true;
    }

    public synchronized void release(List<OrderItem> items) {
        for (OrderItem item : items) {
            stock.merge(item.sku(), item.quantity(), Integer::sum);
        }
    }
}
