package com.urbanmove.reservations.infrastructure.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ReservationControllerTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ReservationController()).build();

    @Test
    void theApiIsStillNotImplemented() throws Exception {
        String reservation = "/api/v1/reservations/" + UUID.randomUUID();

        mvc.perform(get(reservation)).andExpect(status().isNotImplemented());
        for (String path : new String[]{"/api/v1/reservations", reservation + "/confirm", reservation + "/cancel"}) {
            mvc.perform(post(path)).andExpect(status().isNotImplemented());
        }
    }
}
