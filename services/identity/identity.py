import boto3

def create_identity_infrastructure():
    dynamodb = boto3.resource("dynamodb", region_name="us-east-1")

    try:
        table = dynamodb.create_table(
            TableName="UrbanMove_Identity",
            KeySchema=[{"AttributeName": "email", "KeyType": "HASH"}],
            AttributeDefinitions=[{"AttributeName": "email", "AttributeType": "S"}],
            ProvisionedThroughput={"ReadCapacityUnits": 2, "WriteCapacityUnits": 2}
        )
        print("Creando tabla UrbanMove_Identity...")
        table.wait_until_exists()
        print("Tabla creada")
    except Exception as e:
        print(f"La tabla ya existe o hubo un error: {e}")

    sqs = boto3.client("sqs", region_name="us-east-1")

    try:
        response = sqs.create_queue(QueueName="UrbanMove_UserRegistered_Queue")
        print(f"Cola SQS creada: {response['QueueUrl']}")
    except Exception as e:
        print(f"Error creando la cola SQS: {e}")

if __name__ == "__main__":
    create_identity_infrastructure()