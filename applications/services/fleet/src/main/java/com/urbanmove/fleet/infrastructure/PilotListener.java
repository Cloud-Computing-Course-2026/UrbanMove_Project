package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

record PilotListener(PilotInbox inbox, ObjectMapper json) {
    @RabbitListener(queues = "fleet.pilot")
    public void receive(Message message) {
        try {
            if (inbox.accept(json.readTree(message.getBody()), () -> {})) return;
        } catch (IOException invalid) {
            // Do not log the body or parser details.
        }
        throw new AmqpRejectAndDontRequeueException("Invalid Fleet pilot event");
    }
}
