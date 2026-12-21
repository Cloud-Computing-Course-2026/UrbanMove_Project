import json
import os

from pipeline import materialize
from storage import FileStore, S3Store


def lambda_handler(event, context):
    directory = os.environ.get("DATA_LAKE_DIRECTORY")
    store = FileStore(directory) if directory else S3Store(
        os.environ.get("DATA_LAKE_BUCKET", "urbanmove-lake"), os.environ.get("S3_ENDPOINT_URL"))
    if os.environ.get("ANALYTICS_DSN"):
        from postgres import rebuild
        manifest = rebuild(store, os.environ["ANALYTICS_DSN"])
    else:
        manifest = materialize(store)
    return {"statusCode": 200, "body": json.dumps(manifest)}


if __name__ == "__main__":
    print(lambda_handler({}, None)["body"])
