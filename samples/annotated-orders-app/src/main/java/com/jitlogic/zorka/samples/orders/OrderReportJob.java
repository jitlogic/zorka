package com.jitlogic.zorka.samples.orders;

import com.jitlogic.zorka.annotations.Attr;
import com.jitlogic.zorka.annotations.Gauge;
import com.jitlogic.zorka.annotations.Target;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrderReportJob {

    private final OrderService orders;

    public OrderReportJob(OrderService orders) {
        this.orders = orders;
    }

    /** The agent itself traces {@code @Scheduled} methods; the result goes to that span and to a gauge. */
    @Scheduled(fixedDelayString = "${orders.report-interval}")
    @Attr(value = "order.count", to = Target.SPAN)
    @Gauge(value = "app.order.known", unit = "{order}")
    public int report() {
        return orders.count();
    }
}
