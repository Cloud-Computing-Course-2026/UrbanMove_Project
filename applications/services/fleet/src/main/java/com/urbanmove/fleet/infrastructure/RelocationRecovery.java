package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.RelocationDecisions;
import com.urbanmove.fleet.application.RelocationCommands;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
class RelocationRecovery {
    private final RelocationDecisions decisions;

    private final RelocationCommands commands;

    RelocationRecovery(RelocationDecisions decisions, RelocationCommands commands) {
        this.decisions = decisions;
        this.commands = commands;
    }

    @Scheduled(fixedDelay = 30000, initialDelay = 30000)
    void resume() {
        for (var command : commands.due()) {
            try {
                commands.apply(command);
            } catch (RuntimeException failure) {
                LoggerFactory.getLogger(getClass()).warn("Order recovery {}: {}",
                        command.orderId(), failure.getClass().getSimpleName());
            }
        }
        for (var request : decisions.due()) {
            try {
                decisions.recover(request);
            } catch (RuntimeException failure) {
                LoggerFactory.getLogger(getClass()).warn("Relocation recovery {}: {}",
                        request.proposalId(), failure.getClass().getSimpleName());
            }
        }
    }
}
