package com.urbanmove.fleet.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class EventRelayTest {
    @Test
    void emptyOutboxDoesNotPublishOrScheduleRetries() throws Exception {
        var outbox = mock(Outbox.class);
        var transport = mock(Outbox.Transport.class);
        when(outbox.claim()).thenReturn(Optional.empty());

        assertThat(new EventRelay(outbox, transport).sendNext()).isFalse();

        verify(outbox).claim();
        verifyNoMoreInteractions(outbox, transport);
    }
}
