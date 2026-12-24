package com.jitlogic.zorka.samples.orders;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The application without the agent: the annotations change nothing. */
@SpringBootTest
@AutoConfigureMockMvc
class OrdersApplicationTest {

    @Autowired
    private MockMvc mvc;

    private void place(String id, String sku, int quantity, int price, String status) throws Exception {
        mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content("""
                {"id": "%s", "channel": "WEB", "customer": {"id": "c1", "tier": "gold"},
                 "items": [{"sku": "%s", "quantity": %d, "price": %d}]}""".formatted(id, sku, quantity, price)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(status));
    }

    @Test
    void acceptsAndFindsAnOrder() throws Exception {
        place("a1", "BOOK", 2, 30, "ACCEPTED");
        mvc.perform(get("/orders/a1")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
    }

    @Test
    void rejectsWhatIsOutOfStock() throws Exception {
        place("r1", "LAMP", 51, 10, "REJECTED");
    }

    @Test
    void declinedPaymentReturnsTheItems() throws Exception {
        place("d1", "DESK", 5, 2000, "REJECTED");
        place("d2", "DESK", 5, 100, "ACCEPTED");
    }

    @Test
    void unknownOrderIsNotFound() throws Exception {
        mvc.perform(get("/orders/nope")).andExpect(status().isNotFound());
    }
}
