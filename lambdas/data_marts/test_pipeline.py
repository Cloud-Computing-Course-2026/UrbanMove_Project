import importlib.util
import json
import os
from unittest.mock import patch
from pathlib import Path
import tempfile
import unittest

from pipeline import aggregate, encode, materialize
from storage import FileStore


def event(identifier, kind="RideFinished", **data):
    return {"eventId": identifier, "type": kind, "source": "rides",
            "timestamp": "2026-12-14T10:00:00Z",
            "data": {"id": identifier, **data}}


class PipelineTest(unittest.TestCase):
    def test_duplicates_and_exact_money(self):
        first = event("one", preliminaryCost="0.10", durationSeconds=30)
        second = event("two", preliminaryCost="0.20", durationSeconds=60)
        marts = aggregate([first, second, first])
        self.assertEqual("0.30", marts["economy"]["preliminaryCostByCurrency"]["EUR"])
        self.assertEqual(2, marts["mobility"]["finishedRentals"])
        self.assertEqual(90, marts["mobility"]["durationSeconds"])

    def test_legacy_flat_reservations_and_three_marts(self):
        payload = {"eventId": "r1", "eventType": "VehicleReserved", "source": "reservations",
                   "timestamp": "2026-12-14T10:00:00Z", "reservationId": 1}
        marts = aggregate([payload])
        self.assertEqual({"mobility", "economy", "maintenance"}, set(marts))
        self.assertEqual(1, marts["mobility"]["reservationsCreated"])

    def test_conflicting_duplicates_are_rejected(self):
        with self.assertRaises(ValueError):
            aggregate([event("one", preliminaryCost="1"), event("one", preliminaryCost="2")])

    def test_materialization_is_repeatable_and_raw_is_preserved(self):
        with tempfile.TemporaryDirectory() as directory:
            store = FileStore(directory)
            payload = encode(event("one", preliminaryCost="1.25"))
            store.create("raw/one.json", payload)
            first = materialize(store)
            second = materialize(store)
            self.assertEqual(first, second)
            self.assertEqual(payload, store.read("raw/one.json"))
            for key in first["marts"].values():
                self.assertEqual(first["generation"], json.loads(store.read(key))["generation"])

    def test_invalid_events_cannot_activate_a_snapshot(self):
        with tempfile.TemporaryDirectory() as directory:
            store = FileStore(directory)
            store.create("raw/invalid.json", b"{}")
            with self.assertRaises(ValueError):
                materialize(store)
            self.assertEqual([], store.keys("curated/"))


class IngestionTest(unittest.TestCase):
    def module(self):
        path = Path(__file__).parent.parent / "lake_ingestion" / "handler.py"
        spec = importlib.util.spec_from_file_location("lake_ingestion", path)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module

    def test_conflict_cannot_poison_the_lake(self):
        module = self.module()
        with tempfile.TemporaryDirectory() as directory:
            store = FileStore(directory)
            module.ingest(store, event("one", preliminaryCost="1"))
            with self.assertRaises(ValueError):
                module.ingest(store, event("one", preliminaryCost="2"))
            self.assertEqual(1, len(store.keys("raw/")))
            self.assertEqual("1.00", aggregate([json.loads(store.read(store.keys("raw/")[0]))])
                             ["economy"]["preliminaryCostByCurrency"]["EUR"])

    def test_invalid_money_is_rejected_before_persistence(self):
        module = self.module()
        with tempfile.TemporaryDirectory() as directory:
            store = FileStore(directory)
            with self.assertRaises(ValueError):
                module.ingest(store, event("invalid", preliminaryCost="NaN"))
            self.assertEqual([], store.keys("raw/"))
            self.assertEqual([], store.keys("trusted/"))

    def test_sqs_reports_only_failed_records(self):
        module = self.module()
        with tempfile.TemporaryDirectory() as directory:
            with patch.dict(os.environ, {"DATA_LAKE_DIRECTORY": directory}):
                result = module.lambda_handler({"Records": [
                    {"messageId": "valid", "body": json.dumps(event("one"))},
                    {"messageId": "invalid", "body": "{}"}]}, None)
            self.assertEqual([{"itemIdentifier": "invalid"}], result["batchItemFailures"])
            self.assertEqual(1, len(result["ingestedKeys"]))


if __name__ == "__main__":
    unittest.main()
