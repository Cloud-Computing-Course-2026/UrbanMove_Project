package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.RelocationDecisions;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
class RelocationRecovery {
    private final RelocationDecisions decisions;

    RelocationRecovery(RelocationDecisions decisions) { this.decisions = decisions; }

    @Scheduled(fixedDelay = 30000, initialDelay = 30000)
    void resume() {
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
