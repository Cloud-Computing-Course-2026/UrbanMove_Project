"""Dedicated Analytics subscription. Acknowledge only after durable projection."""
import json
import logging
import os
import time

import pika
from ingestion import ingest, object_store
from postgres import rebuild

logging.basicConfig(level=logging.INFO)
store = object_store()
credentials = pika.PlainCredentials(os.environ["RABBITMQ_USER"], os.environ["RABBITMQ_PASSWORD"])
parameters = pika.ConnectionParameters(
    host=os.environ.get("RABBITMQ_HOST", "rabbitmq"), credentials=credentials,
    heartbeat=0, blocked_connection_timeout=30)


def consume():
    connection = pika.BlockingConnection(parameters)
    channel = connection.channel()
    channel.exchange_declare(exchange="urbanmove.events", exchange_type="topic", durable=True)
    channel.exchange_declare(exchange="urbanmove.analytics.failed", exchange_type="fanout", durable=True)
    channel.queue_declare(queue="urbanmove.analytics.failed", durable=True)
    channel.queue_bind(queue="urbanmove.analytics.failed", exchange="urbanmove.analytics.failed")
    channel.queue_declare(queue="urbanmove.analytics.events", durable=True,
                          arguments={"x-dead-letter-exchange": "urbanmove.analytics.failed"})
    channel.queue_bind(queue="urbanmove.analytics.events", exchange="urbanmove.events", routing_key="#")
    channel.basic_qos(prefetch_count=1)

    def receive(ch, method, properties, body):
        try:
            payload = json.loads(body)
            ingest(store, payload)
            rebuild(store, os.environ["ANALYTICS_DSN"])
        except (ValueError, TypeError):
            logging.exception("Invalid event sent to Analytics dead-letter queue")
            ch.basic_nack(delivery_tag=method.delivery_tag, requeue=False)
        except Exception:
            logging.exception("Projection failed, leaving the event for retry")
            time.sleep(2)
            ch.basic_nack(delivery_tag=method.delivery_tag, requeue=True)
        else:
            ch.basic_ack(delivery_tag=method.delivery_tag)

    channel.basic_consume(queue="urbanmove.analytics.events", on_message_callback=receive)
    try:
        # Rebuild after restart even if the previous consumer died after acknowledging.
        rebuild(store, os.environ["ANALYTICS_DSN"])
        channel.start_consuming()
    finally:
        if connection.is_open:
            connection.close()


if __name__ == "__main__":
    while True:
        try:
            consume()
        except Exception:
            logging.exception("Analytics subscription disconnected")
            time.sleep(3)
