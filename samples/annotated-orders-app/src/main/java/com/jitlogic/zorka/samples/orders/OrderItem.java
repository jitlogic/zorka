package com.jitlogic.zorka.samples.orders;

import java.math.BigDecimal;

public record OrderItem(String sku, int quantity, BigDecimal price) {
}
