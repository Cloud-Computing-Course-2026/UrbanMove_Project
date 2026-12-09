package com.urbanmove.identity.io;

import org.springframework.stereotype.Component;

@Component
public class MockEventPublisher implements EventPublisher {
    @Override
    public void publishUserRegistered(String email, String role) {
        // Aquí usaremos Boto3 o el SDK de AWS Java para enviar a SQS/SNS
        System.out.println("Mock Bus [SQS/SNS]: Evento 'UserRegistered' publicado -> " + email);
    }
}