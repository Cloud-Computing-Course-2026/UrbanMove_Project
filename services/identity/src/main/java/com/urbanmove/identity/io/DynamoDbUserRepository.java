package com.urbanmove.identity.io;

import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.model.UserCredential;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

//@Repository
public class DynamoDbUserRepository implements UserRepository {

    private final DynamoDbClient dynamoDbClient;
    private final String TABLE_NAME = "UrbanMove_Credentials";

    public DynamoDbUserRepository(DynamoDbClient dynamoDbClient) {
        this.dynamoDbClient = dynamoDbClient;
    }

    @Override
    public void save(UserCredential user) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("userId", AttributeValue.builder().s(user.getId().toString()).build());
        item.put("email", AttributeValue.builder().s(user.getEmail()).build());
        item.put("passwordHash", AttributeValue.builder().s(user.getPasswordHash()).build());
        item.put("role", AttributeValue.builder().s(user.getRole().name()).build());

        PutItemRequest request = PutItemRequest.builder()
                .tableName(TABLE_NAME)
                .item(item)
                .conditionExpression("attribute_not_exists(email)")
                .build();

        dynamoDbClient.putItem(request);
    }

    @Override
    public Optional<UserCredential> findByEmail(String email) {
        Map<String, AttributeValue> key = new HashMap<>();
        key.put("email", AttributeValue.builder().s(email).build());

        GetItemRequest request = GetItemRequest.builder()
                .tableName(TABLE_NAME)
                .key(key)
                .build();

        GetItemResponse response = dynamoDbClient.getItem(request);

        if (!response.hasItem()) {
            return Optional.empty();
        }

        Map<String, AttributeValue> item = response.item();
        return Optional.of(new UserCredential(
                java.util.UUID.fromString(item.get("userId").s()),
                item.get("email").s(),
                item.get("passwordHash").s(),
                Role.valueOf(item.get("role").s())
        ));
    }
}