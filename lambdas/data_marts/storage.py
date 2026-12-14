"""Object storage adapters. SDK imports remain at the infrastructure boundary."""
from pathlib import Path
import os
import tempfile


class FileStore:
    def __init__(self, directory):
        self.root = Path(directory).resolve()
        self.root.mkdir(parents=True, exist_ok=True)

    def path(self, key):
        path = (self.root / key).resolve()
        if not path.is_relative_to(self.root):
            raise ValueError("Object key escapes the lake")
        return path

    def keys(self, prefix):
        return sorted(str(path.relative_to(self.root)).replace("\\", "/")
                      for path in self.path(prefix).rglob("*") if path.is_file())

    def read(self, key):
        return self.path(key).read_bytes()

    def create(self, key, content):
        path = self.path(key)
        path.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as output:
            temporary = Path(output.name)
            output.write(content)
            output.flush()
            os.fsync(output.fileno())
        try:
            try:
                if os.name == "nt":
                    # Windows rename is atomic and refuses an existing destination.
                    os.rename(temporary, path)
                else:
                    os.link(temporary, path)
            except FileExistsError:
                if path.read_bytes() != content:
                    raise ValueError("Immutable object already exists with different content")
        finally:
            temporary.unlink(missing_ok=True)



class S3Store:
    def __init__(self, bucket, endpoint=None):
        import boto3
        self.client = boto3.client("s3", endpoint_url=endpoint)
        self.bucket = bucket

    def keys(self, prefix):
        pages = self.client.get_paginator("list_objects_v2").paginate(Bucket=self.bucket, Prefix=prefix)
        return sorted(item["Key"] for page in pages for item in page.get("Contents", []))

    def read(self, key):
        return self.client.get_object(Bucket=self.bucket, Key=key)["Body"].read()

    def create(self, key, content):
        from botocore.exceptions import ClientError
        try:
            self.client.put_object(Bucket=self.bucket, Key=key, Body=content,
                                   ContentType="application/json", IfNoneMatch="*")
        except ClientError as error:
            if error.response["Error"]["Code"] not in {"PreconditionFailed", "412"}:
                raise
            if self.read(key) != content:
                raise ValueError("Immutable object already exists with different content") from error
