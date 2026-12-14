"""Lambda entry point with per-record failure reporting."""
import hashlib
import json
import os

from pipeline import encode, event_key, normalize
from storage import FileStore, S3Store


def object_store():
    directory = os.environ.get("DATA_LAKE_DIRECTORY")
    if directory:
        return FileStore(directory)
    return S3Store(os.environ.get("DATA_LAKE_BUCKET", "urbanmove-lake"),
                   os.environ.get("S3_ENDPOINT_URL"))


def ingest(store, payload):
    normalized = normalize(payload)
    store.create(f"trusted/events/{event_key(normalized)}.json", encode(normalized))
    content = encode(payload)
    digest = hashlib.sha256(content).hexdigest()
    key = f"raw/{event_key(normalized)}/{digest}.json"
    store.create(key, content)
    return key


def lambda_handler(event, context):
    store = object_store()
    failures = []
    ingested = []
    for record in event.get("Records", []):
        try:
            body = record.get("body", record)
            payload = json.loads(body) if isinstance(body, str) else body
            ingested.append(ingest(store, payload))
        except Exception:
            identifier = record.get("messageId")
            if identifier is None:
                raise
            failures.append({"itemIdentifier": identifier})
    # Configure ReportBatchItemFailures on the SQS event source.
    return {"batchItemFailures": failures, "ingestedKeys": ingested}
