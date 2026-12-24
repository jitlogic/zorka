package com.jitlogic.zorka.samples.orders;

import java.math.BigDecimal;
import java.util.List;

public record Order(String id, Channel channel, Customer customer, List<OrderItem> items) {

    public BigDecimal total() {
        return items.stream()
                .map(i -> i.price().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
