package com.urbanmove.reservations;

import com.urbanmove.reservations.application.CancelReservation;
import com.urbanmove.reservations.application.ConfirmReservation;
import com.urbanmove.reservations.application.CreateReservation;
import com.urbanmove.reservations.application.EventTransport;
import com.urbanmove.reservations.application.ExpireReservations;
import com.urbanmove.reservations.application.FindReservation;
import com.urbanmove.reservations.application.FleetAssignments;
import com.urbanmove.reservations.application.PendingEvents;
import com.urbanmove.reservations.application.PublishReservationEvents;
import com.urbanmove.reservations.application.ReconcileAssignments;
import com.urbanmove.reservations.application.ReservationEvents;
import com.urbanmove.reservations.application.ReservationRepository;
import com.urbanmove.reservations.application.ReservationUseCases;
import com.urbanmove.reservations.application.UnitOfWork;
import com.urbanmove.reservations.application.VehicleAssignmentRepository;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** Arranque. Aquí se unen los casos de uso con sus adaptadores (ADR-16): así no necesitan anotaciones de Spring. */
@SpringBootApplication
public class ReservationsApplication {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ReservationUseCases reservationUseCases(ReservationRepository reservations, VehicleAssignmentRepository assignments,
                                            ReservationEvents events, UnitOfWork unitOfWork, FleetAssignments fleet,
                                            Clock clock, @Value("${reservations.time-to-live}") Duration timeToLive) {
        return new ReservationUseCases(reservations, assignments, events, unitOfWork, fleet, clock, timeToLive);
    }

    @Bean
    FindReservation findReservation(ReservationUseCases useCases) {
        return useCases.find();
    }

    @Bean
    CreateReservation createReservation(ReservationUseCases useCases) {
        return useCases.create();
    }

    @Bean
    ConfirmReservation confirmReservation(ReservationUseCases useCases) {
        return useCases.confirm();
    }

    @Bean
    CancelReservation cancelReservation(ReservationUseCases useCases) {
        return useCases.cancel();
    }

    @Bean
    ExpireReservations expireReservations(ReservationUseCases useCases) {
        return useCases.expire();
    }

    @Bean
    ReconcileAssignments reconcileAssignments(ReservationUseCases useCases) {
        return useCases.reconcile();
    }

    @Bean
    PublishReservationEvents publishReservationEvents(PendingEvents pending, EventTransport transport) {
        return new PublishReservationEvents(pending, transport);
    }

    public static void main(String[] args) {
        SpringApplication.run(ReservationsApplication.class, args);
    }
}
