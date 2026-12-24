package com.jitlogic.zorka.samples.orders;

import com.jitlogic.zorka.annotations.Label;
import com.jitlogic.zorka.annotations.Timed;
import com.jitlogic.zorka.annotations.Trace;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class PaymentService {

    static final BigDecimal LIMIT = new BigDecimal("5000");

    /** Only larger payments get a span; the metric counts all of them. */
    @Trace(value = "charge ${customer.tier:standard}", when = "${amount} >= 100")
    @Timed(value = "app.payment.duration",
           labels = @Label(value = "customer.tier", expr = "${customer.tier:standard}",
                           allow = {"standard", "gold"}))
    public boolean charge(Customer customer, BigDecimal amount) {
        return amount.compareTo(LIMIT) <= 0;
    }
}
