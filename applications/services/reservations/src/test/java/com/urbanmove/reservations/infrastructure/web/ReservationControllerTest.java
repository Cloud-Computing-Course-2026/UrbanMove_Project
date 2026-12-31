package com.urbanmove.reservations.infrastructure.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.urbanmove.reservations.application.FindReservation;
import com.urbanmove.reservations.application.StaleVersionException;
import com.urbanmove.reservations.support.TestTokens;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;

/** Fallos que no se pueden provocar con la base en marcha. */
class ReservationControllerTest {
    private final FindReservation find = mock(FindReservation.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ReservationController(null, find, null, null))
            .setCustomArgumentResolvers(new AuthenticatedUserResolver(new JwtVerifier(TestTokens.SECRET, TestTokens.ISSUER)))
            .setControllerAdvice(new ApiErrors()).build();

    @Test
    void aTemporaryDatabaseFailureAnswers503() throws Exception {
        for (RuntimeException failure : new RuntimeException[]{new StaleVersionException(),
                new CannotGetJdbcConnectionException("base", new SQLException()),
                new CannotCreateTransactionException("base")}) {
            active(failure).andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "1"))
                    .andExpect(jsonPath("$.code").value("UNAVAILABLE"));
        }
    }

    @Test
    void anUnexpectedFailureDoesNotShowItsDetails() throws Exception {
        active(new IllegalStateException("detalle interno")).andExpect(status().isInternalServerError())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail").value("Error inesperado"));
    }

    private ResultActions active(RuntimeException failure) throws Exception {
        doThrow(failure).when(find).active(any());
        return mvc.perform(get("/api/v1/reservations/active")
                .header("Authorization", "Bearer " + TestTokens.validFor(UUID.randomUUID())));
    }
}
