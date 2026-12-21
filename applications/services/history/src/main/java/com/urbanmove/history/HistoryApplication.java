package com.urbanmove.history;

import com.urbanmove.history.application.GetUserHistory;
import com.urbanmove.history.application.ProcessedEventRepository;
import com.urbanmove.history.application.RecordUserActivity;
import com.urbanmove.history.application.UnitOfWork;
import com.urbanmove.history.application.UserHistoryRepository;
import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * Arranque de Historial (ADR-22). Aquí se crean los casos de uso con sus adaptadores (ADR-16):
 * así las clases de la aplicación no necesitan anotaciones de Spring.
 */
@SpringBootApplication
public class HistoryApplication {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    RecordUserActivity recordUserActivity(UserHistoryRepository entries, ProcessedEventRepository processedEvents,
                                          UnitOfWork unitOfWork, Clock clock) {
        return new RecordUserActivity(entries, processedEvents, unitOfWork, clock);
    }

    @Bean
    GetUserHistory getUserHistory(UserHistoryRepository entries) {
        return new GetUserHistory(entries);
    }

    public static void main(String[] args) {
        SpringApplication.run(HistoryApplication.class, args);
    }
}
