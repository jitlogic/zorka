package com.jitlogic.zorka.samples.orders;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Not annotated: the agent traces HTTP requests by itself. */
@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    public Receipt place(@RequestBody Order order) {
        return orders.place(order);
    }

    @GetMapping("/{id}")
    public Receipt find(@PathVariable("id") String id) {
        return orders.find(id);
    }
}
